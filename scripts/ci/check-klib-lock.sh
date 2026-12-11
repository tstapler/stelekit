#!/usr/bin/env bash
# Fails when third_party/kmp_klibs/wasmjs.lock.json is out of date. Gradle writes it, because only
# Gradle resolves Kotlin Multiplatform variants from Gradle module metadata. Arguments go to Gradle.
#
# --needed BASE_SHA prints needed=true|false: whether anything that decides the lock changed since BASE.
set -euo pipefail
cd "$(dirname "$0")/../.."

lock=third_party/kmp_klibs/wasmjs.lock.json

if [ "${1:-}" = "--needed" ]; then
  base=${2:-}
  inputs=(':(glob)**/*.gradle.kts' gradle.properties gradle kotlin-js-store third_party/kmp_klibs
    third_party/web_bundler/package.json scripts/ci/check-klib-lock.sh)
  # An unknown base (first push, force push) means check.
  if git rev-parse --quiet --verify "$base^{commit}" >/dev/null &&
    git diff --quiet "$base...HEAD" -- "${inputs[@]}"; then
    echo "needed=false"
  else
    echo "needed=true"
  fi
  exit 0
fi

./gradlew -PenableJs=true :kmp:dumpWasmJsKlibLock "$@"

if [ -n "$(git status --porcelain -- "$lock")" ]; then
  git diff -- "$lock"
  echo "$lock is out of date. Run scripts/ci/check-klib-lock.sh and commit the result."
  exit 1
fi
