#!/usr/bin/env bash
# Converts a desktop-run JFR recording to collapsed stacks (CPU and alloc) and keeps the 20 newest recordings.
#   scripts/convert-jfr.sh [file.jfr]      # default: the newest in kmp/build/profiles
set -euo pipefail
export LC_ALL=C
dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/kmp/build/profiles"
jfr="${1:-}"
# Timestamped names sort by age.
for f in "$dir"/run-*.jfr; do
  [[ -n "${1:-}" || ! -f "$f" ]] || jfr="$f"
done
if [[ ! -f "$jfr" ]]; then
  echo "convert-jfr: no JFR file found in $dir"
  exit 0
fi
echo "JFR saved: $jfr ($(($(wc -c <"$jfr") / 1024))KB)"
jfrconv="$(command -v jfrconv || true)"
if [[ -z "$jfrconv" ]]; then
  echo "(install async-profiler for conversion: brew install async-profiler)"
  exit 0
fi
stem="${jfr%.jfr}"
# --cpu reads the async-profiler agent's samples, so it is empty when the agent was not active.
"$jfrconv" --cpu -o collapsed "$jfr" "$stem-cpu.collapsed" || true
if [[ -s "$stem-cpu.collapsed" ]]; then
  echo "CPU stacks:   $stem-cpu.collapsed"
else
  rm -f "$stem-cpu.collapsed"
  echo "CPU stacks:   (empty: async-profiler agent was not active)"
fi
"$jfrconv" --alloc -o collapsed "$jfr" "$stem-alloc.collapsed" || true
[[ ! -s "$stem-alloc.collapsed" ]] || echo "Alloc stacks: $stem-alloc.collapsed"

recordings=()
for f in "$dir"/run-*.jfr; do
  [[ ! -f "$f" ]] || recordings+=("$f")
done
for ((i = 0; i < ${#recordings[@]} - 20; i++)); do
  old="${recordings[i]%.jfr}"
  rm -f "$old.jfr" "$old-cpu.collapsed" "$old-alloc.collapsed"
done
