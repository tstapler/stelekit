#!/usr/bin/env bash
# Fails when //kmp:web_dist or //kmp:web_klib omits a source file: Bazel would then keep a stale
# build after editing it.
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/../.."

tracked=$(git -c core.quotePath=false ls-files kmp/src/commonMain kmp/src/wasmJsMain | grep -vE '/BUILD\.bazel$|^kmp/src/commonMain/bazel_stubs/' | sort)
status=0

# $1: target name, $2: query listing the files it declares.
check() {
  local query declared missing
  query=$(bazel query "$2")
  declared=$(sed -e 's|^//||' -e 's|^:||' -e 's|:|/|' <<<"$query" | sort)
  missing=$(comm -23 <(echo "$tracked") <(echo "$declared"))
  if [ -n "$missing" ]; then
    echo "Not an input of $1 (add the package's web_srcs filegroup to kmp/BUILD.bazel):"
    echo "$missing"
    status=1
  else
    echo "$1 declares every file checked."
  fi
}

check //kmp:web_dist 'labels(srcs, labels(srcs, //kmp:web_dist))'

# The Gradle-free compile takes Kotlin sources only.
tracked=$(grep '\.kt$' <<<"$tracked")
check //kmp:web_klib 'labels(srcs, labels(srcs, //kmp:web_klib) + labels(common_srcs, //kmp:web_klib))'
exit "$status"
