#!/usr/bin/env bash
# Bazel port of `./gradlew :kmp:jvmTestProfile`: runs GraphLoadTimingTest + UserSessionBenchmarkTest under JFR and
# the async-profiler wall-clock agent, then writes the same kmp/build/reports/* files and benchmarks/history summary.
#
#   scripts/bench/graph-load-profile.sh [--ap-lib /path/libasyncProfiler.so] [--graph /path] [--config XLARGE] [--saf]
#
# Env: BAZEL (default `bazel`), BAZEL_ARGS (extra args, e.g. a lock/timeout wrapper goes in BAZEL itself).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
REPORTS="$ROOT/kmp/build/reports"
AP_LIB="${AP_LIB:-}"; GRAPH=""; CONFIG="XLARGE"; SAF=false
while [[ $# -gt 0 ]]; do
  case "$1" in
    --ap-lib) AP_LIB="$2"; shift 2 ;;
    --graph) GRAPH="$2"; shift 2 ;;
    --config) CONFIG="$2"; shift 2 ;;
    --saf) SAF=true; shift ;;
    *) echo "unknown arg $1" >&2; exit 2 ;;
  esac
done
if [[ -z "$AP_LIB" ]]; then
  for c in "$ROOT/async-profiler-4.4-linux-x64/lib/libasyncProfiler.so" /opt/homebrew/lib/libasyncProfiler.dylib \
           /usr/local/lib/libasyncProfiler.dylib /usr/local/lib/libasyncProfiler.so; do
    [[ -f "$c" ]] && { AP_LIB="$c"; break; }
  done
fi
rm -rf "$REPORTS"; mkdir -p "$REPORTS"
WALL="$REPORTS/graph-load-wall.jfr"

# Same JVM flags as the Gradle task; JAVA_TOOL_OPTIONS because the agent path and output dir are per-run.
OPTS="-Djava.awt.headless=true -XX:+FlightRecorder -XX:StartFlightRecording=filename=$REPORTS/graph-load.jfr,settings=profile,dumponexit=true"
OPTS="$OPTS -Dbenchmark.output.dir=$REPORTS -DSTELEKIT_GRAPH_PATH=$GRAPH -DSTELEKIT_BENCH_CONFIG=$CONFIG -Dstelekit.benchmark.saf=$SAF"
[[ -n "$AP_LIB" ]] && OPTS="$OPTS -agentpath:$AP_LIB=start,event=wall,interval=10ms,file=$WALL"

# test_filter is a regex. No cache: a profile of a cached result is meaningless. Only these two classes, as in jvmTestProfile.
# shellcheck disable=SC2086  # BAZEL and BAZEL_ARGS are word-split on purpose
${BAZEL:-bazel} test //kmp/src/jvmTest/kotlin:jvm_tests ${BAZEL_ARGS:-} \
  --test_filter='dev.stapler.stelekit.benchmark.(GraphLoadTimingTest|UserSessionBenchmarkTest)' \
  --test_env="JAVA_TOOL_OPTIONS=$OPTS" --cache_test_results=no --strategy=TestRunner=local --test_output=all || exit $?

JFR="$REPORTS/graph-load.jfr"
JFRCONV="$(command -v jfrconv || true)"
[[ -z "$JFRCONV" && -n "$AP_LIB" && -x "$(dirname "$AP_LIB")/../bin/jfrconv" ]] && JFRCONV="$(dirname "$AP_LIB")/../bin/jfrconv"
ALLOC="$REPORTS/graph-load-alloc.collapsed"; CPU="$REPORTS/graph-load-cpu.collapsed"
if [[ -n "$JFRCONV" && -f "$JFR" ]]; then
  "$JFRCONV" --alloc -o collapsed "$JFR" "$ALLOC" || true
  "$JFRCONV" --alloc "$JFR" "$REPORTS/flamegraph.html" || true
  # Wall (agent) when present, else JFR CPU samples; keep coroutine worker threads, strip the "[thread];" prefix.
  SRC="$JFR"; MODE=(); [[ -f "$WALL" ]] && { SRC="$WALL"; MODE=(--wall); }
  "$JFRCONV" "${MODE[@]}" --threads -o collapsed "$SRC" "$REPORTS/threads.collapsed" || true
  if [[ -f "$REPORTS/threads.collapsed" ]]; then
    grep '^\[DefaultDispatcher-worker-' "$REPORTS/threads.collapsed" | sed 's/^\[[^]]*\];//' | grep -v '^[[:space:]]*$' > "$CPU" || true
    if [[ ! -s "$CPU" ]]; then
      if [[ -f "$WALL" ]]; then "$JFRCONV" --wall -o collapsed "$WALL" "$CPU" || true; else cp "$REPORTS/threads.collapsed" "$CPU"; fi
    fi
    rm -f "$REPORTS/threads.collapsed"
  fi
else
  echo "jfrconv not found (async-profiler bin); skipping collapsed stacks" >&2
fi
python3 "$ROOT/scripts/bench/gen-benchmark-summary.py" "$ROOT" "$REPORTS"
