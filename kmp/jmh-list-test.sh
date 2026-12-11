#!/usr/bin/env bash
# $1: the jvm_benchmark launcher; the rest: the benchmark sources. Lists the benchmarks without running them.
set -euo pipefail
list=$("$1" -l)
echo "$list"
shift
for src in "$@"; do
  class=$(basename "$src" .kt)
  grep -q "\.benchmarks\.$class\." <<<"$list" || { echo "JMH registered no benchmark of $class" >&2; exit 1; }
done
[[ $# -gt 0 ]]
