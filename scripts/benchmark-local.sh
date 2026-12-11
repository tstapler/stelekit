#!/usr/bin/env bash
# scripts/benchmark-local.sh — Run the graph-load benchmark locally (Bazel) and render flamegraph PNGs.
#
# Usage:
#   ./scripts/benchmark-local.sh /path/to/your/graph   # real graph (recommended — most representative)
#   ./scripts/benchmark-local.sh                        # synthetic SMALL only (200 pages, same as CI)
#   BENCH_CONFIG=MEDIUM ./scripts/benchmark-local.sh    # synthetic size (TINY/SMALL/MEDIUM/LARGE/XLARGE/MESH)
#                                                       # XLARGE does not finish within the 900s test timeout
#   SAF_LATENCY=true ./scripts/benchmark-local.sh /path  # simulate Android SAF (50ms write)
#
# Prerequisites: librsvg (`brew install librsvg` / `apt-get install librsvg2-bin`) for PNGs, and
# async-profiler for flamegraphs (`brew install async-profiler`, or unpack the release tarball at
# async-profiler-4.4-linux-x64/ in the repo root, or set AP_LIB).
#
# Outputs in kmp/build/reports/:
#   graph-load.jfr              — raw JFR recording (alloc + CPU)
#   graph-load-wall.jfr         — async-profiler wall-clock recording
#   graph-load-alloc.collapsed  — allocation stacks (collapsed)
#   graph-load-cpu.collapsed    — wall-clock stacks filtered to coroutine threads
#   flamegraph.html             — interactive allocation flamegraph
#   flamegraph-alloc.png        — allocation flamegraph image
#   flamegraph-cpu.png          — wall-clock CPU flamegraph image

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPORTS="$ROOT/kmp/build/reports"
cd "$ROOT"

ARGS=(--config "${BENCH_CONFIG:-SMALL}")
[[ -n "${1:-}" ]] && ARGS+=(--graph "$(cd "$1" && pwd)")
[[ "${SAF_LATENCY:-}" == "true" ]] && ARGS+=(--saf)
rm -f "$REPORTS"/flamegraph-{alloc,cpu}.{svg,png}
scripts/bench/graph-load-profile.sh "${ARGS[@]}"

SHORT_SHA=$(git rev-parse --short HEAD 2>/dev/null || echo "local")

flamegraph() { # <name> <colors> <title>
    local in="$REPORTS/graph-load-$1.collapsed" svg="$REPORTS/flamegraph-$1.svg"
    [[ -f "$in" ]] || return 0
    ${BAZEL:-bazel} run //tools/flamegraph -- --width 1800 --title "$3" --colors "$2" --output "$svg" "$in"
    if command -v rsvg-convert &>/dev/null; then
        rsvg-convert -w 1800 "$svg" -o "${svg%.svg}.png"
    else
        echo "  (skipping PNG — install librsvg)"
    fi
}
flamegraph alloc mem "Alloc flamegraph ($SHORT_SHA)"
flamegraph cpu java "CPU flamegraph — wall-clock, coroutine threads ($SHORT_SHA)"

echo ""
echo "── Results in $REPORTS/ ──"
for f in graph-load.jfr graph-load-wall.jfr graph-load-alloc.collapsed \
          graph-load-cpu.collapsed flamegraph.html flamegraph-alloc.png flamegraph-cpu.png; do
    [[ -f "$REPORTS/$f" ]] && echo "  $f"
done
