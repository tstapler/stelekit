#!/usr/bin/env bash
# Full coverage baseline: every Bazel JVM and Android unit test target under the JaCoCo agent
# (bazel-diff-coverage.py --baseline). Writes jacoco.xml, jacoco-android.xml, totals.json and
# runtime.json (wall-clock seconds, peak RSS and exit code per tier) into the output directory.
#
# Usage: scripts/ci/coverage-run.sh [outdir]      (default: coverage-baseline-out)
# Env:   TIER_TIMEOUT (default 90m), SAMPLE_SECS (default 5), BAZEL_FLAGS, BAZEL_ANDROID_FLAGS
#
# A failing tier does not stop the run: both tiers and the totals are still written. The script then
# exits nonzero, because some targets (:common_tests) run nowhere else.
set -uo pipefail

repo_root=$(git rev-parse --show-toplevel)
cd "$repo_root" || exit 1
out=${1:-coverage-baseline-out}
mkdir -p "$out"
rm -f "$out"/jacoco.xml "$out"/jacoco-jvm.xml "$out"/jacoco-android.xml "$out"/totals.json
runtime_json="$out/runtime.json"
echo '{}' > "$runtime_json"
tier_timeout=${TIER_TIMEOUT:-90m}
sample_secs=${SAMPLE_SECS:-5}

record() { # tier seconds peak_rss_mb exit_code command
    python3 - "$runtime_json" "$@" <<'PY'
import json, sys
path, tier, secs, rss, code, cmd = sys.argv[1:7]
data = json.load(open(path))
data[tier] = {"wall_clock_seconds": int(secs), "peak_rss_mb": int(rss), "exit_code": int(code), "command": cmd}
json.dump(data, open(path, "w"), indent=2, sort_keys=True)
PY
}

jvm_rss_mb() { # sum RSS (MB) of the Bazel server, its workers and the test JVMs
    ps -eo rss,args --no-headers | awk '/[j]ava/ && /[b]azel/ {s+=$1} END {printf "%d", s/1024}'
}

measure() { # tier command...
    local tier=$1; shift
    local start peak=0 now rss pid code
    start=$(date +%s)
    "$@" &
    pid=$!
    while kill -0 "$pid" 2>/dev/null; do
        rss=$(jvm_rss_mb); [ "$rss" -gt "$peak" ] && peak=$rss
        sleep "$sample_secs"
    done
    wait "$pid"; code=$?
    now=$(date +%s)
    record "$tier" "$((now - start))" "$peak" "$code" "$*"
    echo "coverage-run: $tier exit=$code seconds=$((now - start)) peak_rss_mb=$peak" >&2
    if [ "$code" -ne 0 ]; then
        echo "::error::coverage-run: $tier exited $code (3 = failing tests); see the log"
        broken=1
    fi
}
broken=0

cov=(timeout "$tier_timeout" scripts/ci/bazel-diff-coverage.py --baseline --out "$out" --tier)

if scripts/jvm-display-check.sh; then
    measure jvm_jvmTest scripts/jvm-display-check.sh -- "${cov[@]}" jvm
else
    # No display and no Xvfb (local Wayland-only box): Compose Desktop UI tests fail with XToolkit
    # errors, so UI coverage is understated. CI installs xvfb.
    echo "coverage-run: NO DISPLAY - UI tests will fail; coverage of UI code is understated" >&2
    python3 - "$runtime_json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["jvm_display_available"] = False
json.dump(d, open(sys.argv[1], "w"), indent=2, sort_keys=True)
PY
    measure jvm_jvmTest "${cov[@]}" jvm
fi
mv -f "$out/jacoco-jvm.xml" "$out/jacoco.xml" 2>/dev/null

measure android_testDebugUnitTest "${cov[@]}" android

# Totals straight from the XML report-level counters (run output, not an estimate).
python3 - "$out" <<'PY'
import sys, xml.etree.ElementTree as ET, os, json
out = sys.argv[1]
totals, missing = {}, []
for name in ("jacoco.xml", "jacoco-android.xml"):
    p = os.path.join(out, name)
    if not os.path.isfile(p):
        missing.append(name)
        continue
    root = ET.parse(p).getroot()
    t = {}
    for c in root.findall("counter"):
        covered, missed = int(c.get("covered")), int(c.get("missed"))
        t[c.get("type").lower()] = {"covered": covered, "total": covered + missed,
                                    "pct": round(100 * covered / max(1, covered + missed), 1)}
    totals[name] = t
json.dump(totals, open(os.path.join(out, "totals.json"), "w"), indent=2)
print(json.dumps(totals, indent=2))
if missing:
    sys.exit("coverage-run: missing report(s): " + ", ".join(missing))
PY
totals_code=$?
[ "$totals_code" -eq 0 ] && [ "$broken" -eq 0 ]
