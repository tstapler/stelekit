#!/usr/bin/env bash
# Regenerates the checked-in Compose resource accessors that //kmp:web_klib compiles.
# It never deletes: a file Gradle no longer generates is reported for you to `git rm`.
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/../.."

./gradlew -PenableJs=true :kmp:generateComposeResClass :kmp:generateResourceAccessorsForCommonMain \
  :kmp:generateExpectResourceCollectorsForCommonMain :kmp:generateActualResourceCollectorsForWasmJsMain "$@"

from=kmp/build/generated/compose/resourceGenerator/kotlin
to=kmp/src/generated/compose-resources
mkdir -p "$to/commonMain" "$to/wasmJsMain"
cp -r "$from/commonResClass" "$from/commonMainResourceAccessors" "$from/commonMainResourceCollectors" "$to/commonMain/"
cp -r "$from/wasmJsMainResourceCollectors" "$to/wasmJsMain/"

status=0
for source_set in commonMain wasmJsMain; do
  while IFS= read -r file; do
    if [ ! -f "$from/${file#"$to/$source_set/"}" ]; then
      echo "Stale, no longer generated: $file"
      status=1
    fi
  done < <(find "$to/$source_set" -type f -name '*.kt')
done
exit "$status"
