#!/usr/bin/env bash
# $1: the jvm_benchmark launcher. Lists the benchmarks without running them.
set -euo pipefail
list=$("$1" -l)
echo "$list"
for class in AhoCorasickBenchmark MarkdownEngineBenchmark SearchBenchmark; do
  grep -q "\.benchmarks\.$class\." <<<"$list" || { echo "JMH registered no benchmark of $class" >&2; exit 1; }
done
