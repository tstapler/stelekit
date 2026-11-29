#!/usr/bin/env bash
# Fails when a checked-in copy of something Gradle generates or resolves is out of date. Bazel builds
# from these copies, so a stale one ships old code or old libraries. Run in CI and before the site
# deploys. It never deletes: a committed file Gradle no longer generates is reported for `git rm`.
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/../.."

./gradlew -PenableJs=true :kmp:generateCommonMainSteleDatabase :kmp:generateCommonMainTelemetryDatabase \
  :kmp:generateDemoFileSystem :kmp:dumpWasmJsKlibLock "$@"

status=0

# $1: directory Gradle generates, $2: its checked-in copy.
mirror() {
  cp -r "$1/." "$2/"
  local stale
  stale=$(comm -23 \
    <(cd "$2" && find . -type f -name '*.kt' | sort) \
    <(cd "$1" && find . -type f -name '*.kt' | sort))
  if [ -n "$stale" ]; then
    echo "Committed in $2 but no longer generated (git rm these):"
    echo "$stale"
    status=1
  fi
}

sqldelight=kmp/build/generated/sqldelight/code
mirror "$sqldelight/SteleDatabase/commonMain" kmp/src/generated/sqldelight
mirror "$sqldelight/TelemetryDatabase/commonMain" kmp/src/generated/sqldelight-telemetry

scripts/ci/sync-compose-resources.sh "$@" || status=1

paths=(
  kmp/src/generated
  third_party/kmp_klibs
  kmp/src/commonMain/kotlin/dev/stapler/stelekit/platform/DemoFileSystem.kt
)
if [ -n "$(git status --porcelain -- "${paths[@]}")" ]; then
  git status --porcelain -- "${paths[@]}"
  git diff -- "${paths[@]}"
  status=1
fi

if [ "$status" -ne 0 ]; then
  echo "Generated sources are out of date. Run scripts/ci/check-generated-sources.sh and commit the result."
fi
exit "$status"
