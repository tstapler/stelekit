#!/usr/bin/env bash
# Fails when a klib lock under third_party/kmp_klibs (wasmJs, iOS simulator) is out of date. Gradle
# writes them, because only Gradle resolves Kotlin Multiplatform variants from Gradle module metadata.
# Arguments go to Gradle.
set -euo pipefail
cd "$(dirname "$0")/../.."

locks=(third_party/kmp_klibs/wasmjs.lock.json third_party/kmp_klibs/ios_simulator_arm64.lock.json)

./gradlew -PenableJs=true :kmp:dumpWasmJsKlibLock :kmp:dumpIosKlibLock "$@"

if [ -n "$(git status --porcelain -- "${locks[@]}")" ]; then
  git diff -- "${locks[@]}"
  echo "A klib lock is out of date. Run scripts/ci/check-klib-lock.sh and commit the result."
  exit 1
fi
