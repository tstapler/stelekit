#!/usr/bin/env bash
# Fails when a checked-in generated source (SQLDelight, Compose resource accessors, DemoFileSystem.kt)
# is out of date. Bazel builds from these copies. Run in CI and before the site deploys; arguments go
# to `bazel run`. It never deletes: a committed file no longer generated is reported for `git rm`.
# The wasm library lock has its own check: check-klib-lock.sh.
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/../.."

# The generators must be the versions of the runtimes the generated code is compiled against.
version_of() { sed -n "s/.*\"$1:\([^\"]*\)\".*/\1/p" MODULE.bazel | head -n 1; }
sqldelight=$(version_of app.cash.sqldelight:runtime-jvm)
compose=$(version_of org.jetbrains.compose.components:components-resources-desktop)
if [ -z "$sqldelight" ] || [ -z "$compose" ] ||
  ! grep -qF "\"app.cash.sqldelight:core:$sqldelight\"" MODULE.bazel ||
  ! grep -qF "\"compose-gradle-plugin\", \"$compose\"" MODULE.bazel; then
  echo "codegen_maven in MODULE.bazel must use SQLDelight '$sqldelight' and Compose '$compose' (the runtime versions there)."
  exit 1
fi
# The remaining Gradle build applies these plugins too, until settings.gradle.kts is deleted.
if [ -f settings.gradle.kts ] &&
  { ! grep -qF "id(\"app.cash.sqldelight\") version \"$sqldelight\"" settings.gradle.kts ||
    ! grep -qF "id(\"org.jetbrains.compose\") version \"$compose\"" settings.gradle.kts; }; then
  echo "settings.gradle.kts must use SQLDelight '$sqldelight' and Compose '$compose'."
  exit 1
fi

out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
bazel run "$@" //tools/codegen:generate -- "$PWD" "$out"

status=0

# $1: a generated directory, relative to both $out and the repository.
mirror() {
  cp -r "$out/$1/." "$1/"
  local stale
  stale=$(comm -23 \
    <(cd "$1" && find . -type f -name '*.kt' | sort) \
    <(cd "$out/$1" && find . -type f -name '*.kt' | sort))
  if [ -n "$stale" ]; then
    echo "Committed in $1 but no longer generated (git rm these):"
    echo "$stale"
    status=1
  fi
}

mirror kmp/src/generated/sqldelight
mirror kmp/src/generated/sqldelight-telemetry
mirror kmp/src/generated/compose-resources/commonMain
mirror kmp/src/generated/compose-resources/wasmJsMain

demo=kmp/src/commonMain/kotlin/dev/stapler/stelekit/platform/DemoFileSystem.kt
cp "$out/$demo" "$demo"

paths=(kmp/src/generated "$demo")
if [ -n "$(git status --porcelain -- "${paths[@]}")" ]; then
  git status --porcelain -- "${paths[@]}"
  git diff -- "${paths[@]}"
  status=1
fi

if [ "$status" -ne 0 ]; then
  echo "Generated sources are out of date. Run scripts/ci/check-generated-sources.sh and commit the result."
fi
exit "$status"
