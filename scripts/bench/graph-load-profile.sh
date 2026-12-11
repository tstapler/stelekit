#!/usr/bin/env bash
# Runs GraphLoadTimingTest + UserSessionBenchmarkTest under JFR and the async-profiler wall-clock agent, then
# writes kmp/build/reports/* and a benchmarks/history summary.
#
#   scripts/bench/graph-load-profile.sh [--ap-lib /path/libasyncProfiler.so] [--graph /path] [--config TINY|SMALL|MEDIUM|LARGE|XLARGE|MESH] [--saf]
#
# Env: BAZEL (default `bazel`), BAZEL_ARGS (extra args, e.g. a lock/timeout wrapper goes in BAZEL itself).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
REPORTS="$ROOT/kmp/build/reports"
AP_LIB="${AP_LIB:-}"; GRAPH=""; CONFIG="SMALL"; SAF=false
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
           /usr/local/lib/libasyncProfiler.dylib /usr/local/lib/libasyncProfiler.so \
           /home/linuxbrew/.linuxbrew/lib/libasyncProfiler.so; do
    [[ -f "$c" ]] && { AP_LIB="$c"; break; }
  done
fi
mkdir -p "$REPORTS"
# Only this run's outputs: other tools share the directory.
for f in graph-load.jfr graph-load-wall.jfr graph-load-alloc.collapsed graph-load-cpu.collapsed threads.collapsed \
         flamegraph.html benchmark-load.json benchmark-jank.json benchmark-query-stats.json benchmark-session.json \
         benchmark-session-saf.json benchmark-session-spans.json benchmark-session-query-stats.json; do
  rm -f "$REPORTS/$f"
done
WALL="$REPORTS/graph-load-wall.jfr"

# Per-run flags only (heap etc. are on the target). Each is quoted because JAVA_TOOL_OPTIONS splits on spaces.
OPTS=""
opt() { OPTS="$OPTS \"$1\""; }
opt -XX:+FlightRecorder
opt "-XX:StartFlightRecording=filename=$REPORTS/graph-load.jfr,settings=profile,dumponexit=true"
opt "-Dbenchmark.output.dir=$REPORTS"
opt "-DSTELEKIT_GRAPH_PATH=$GRAPH"
opt "-DSTELEKIT_BENCH_CONFIG=$CONFIG"
opt "-Dstelekit.benchmark.saf=$SAF"
[[ -n "$AP_LIB" ]] && opt "-agentpath:$AP_LIB=start,event=wall,interval=10ms,file=$WALL"

# No cache: a profile of a cached result is meaningless.
# shellcheck disable=SC2086  # BAZEL and BAZEL_ARGS are word-split on purpose
${BAZEL:-bazel} test //kmp/src/jvmTest/kotlin:graph_load_profile ${BAZEL_ARGS:-} \
  --test_env="JAVA_TOOL_OPTIONS=$OPTS" --cache_test_results=no --strategy=TestRunner=local --test_output=all || exit $?

JFR="$REPORTS/graph-load.jfr"
JFRCONV="$(command -v jfrconv || true)"
[[ -z "$JFRCONV" && -n "$AP_LIB" && -x "$(dirname "$AP_LIB")/../bin/jfrconv" ]] && JFRCONV="$(dirname "$AP_LIB")/../bin/jfrconv"
ALLOC="$REPORTS/graph-load-alloc.collapsed"; CPU="$REPORTS/graph-load-cpu.collapsed"
if [[ -n "$JFRCONV" && -f "$JFR" ]]; then
  "$JFRCONV" --alloc -o collapsed "$JFR" "$ALLOC"
  "$JFRCONV" --alloc "$JFR" "$REPORTS/flamegraph.html"
  # Wall (agent) when present, else JFR CPU samples; keep coroutine worker threads, strip the "[thread];" prefix.
  SRC="$JFR"; MODE=(); [[ -f "$WALL" ]] && { SRC="$WALL"; MODE=(--wall); }
  # bash 3.2 treats an empty array as unbound under set -u.
  "$JFRCONV" ${MODE[@]+"${MODE[@]}"} --threads -o collapsed "$SRC" "$REPORTS/threads.collapsed"
  grep '^\[DefaultDispatcher-worker-' "$REPORTS/threads.collapsed" | sed 's/^\[[^]]*\];//' | grep -v '^[[:space:]]*$' > "$CPU" || true
  if [[ ! -s "$CPU" ]]; then
    if [[ -f "$WALL" ]]; then "$JFRCONV" --wall -o collapsed "$WALL" "$CPU"; else cp "$REPORTS/threads.collapsed" "$CPU"; fi
  fi
  rm -f "$REPORTS/threads.collapsed"
else
  echo "jfrconv not found (async-profiler bin); skipping collapsed stacks" >&2
fi
python3 "$ROOT/scripts/bench/gen-benchmark-summary.py" "$ROOT" "$REPORTS"
