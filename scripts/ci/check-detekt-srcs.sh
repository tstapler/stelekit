#!/usr/bin/env bash
# Fails when //kmp:detekt would skip a Kotlin file: a glob stops silently at a nested BUILD.bazel.
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/../.."
# Every *Main source set is linted, so a new one is checked too. wasmJsMain is the one not linted yet.
# Assigned first: set -e does not see failures inside <(...).
tracked=$(git ls-files kmp/src | grep -E '^kmp/src/[A-Za-z0-9]+Main/kotlin/.*\.kt$' | grep -v '^kmp/src/wasmJsMain/' | sort)
query=$(bazel query 'labels(srcs, labels(srcs, //kmp:detekt))')
missing=$(comm -23 <(echo "$tracked") <(sed 's|^//||; s|:|/|' <<<"$query" | sort))
if [ -n "$missing" ]; then
  echo "Not linted by //kmp:detekt (add the package's detekt_srcs filegroup to kmp/BUILD.bazel):"
  echo "$missing"
  exit 1
fi
