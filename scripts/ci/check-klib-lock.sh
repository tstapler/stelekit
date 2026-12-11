#!/usr/bin/env bash
# Fails when third_party/kmp_klibs/wasmjs.lock.json is out of date. Gradle writes it, because only
# Gradle resolves Kotlin Multiplatform variants from Gradle module metadata. Arguments go to Gradle.
set -euo pipefail
cd "$(dirname "$0")/../.."

lock=third_party/kmp_klibs/wasmjs.lock.json

./gradlew -PenableJs=true :kmp:dumpWasmJsKlibLock "$@"

if [ -n "$(git status --porcelain -- "$lock")" ]; then
  git diff -- "$lock"
  echo "$lock is out of date. Run scripts/ci/check-klib-lock.sh and commit the result."
  exit 1
fi
