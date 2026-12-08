#!/usr/bin/env bash
# Re-sign the Bazel-built APK with the release keystore (Bazel signs android_binary with a debug key).
# usage: sign-android-release.sh <in.apk> <out.apk>
# env:   ANDROID_KEYSTORE_PATH, ANDROID_STORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD
# Without ANDROID_KEYSTORE_PATH this fails: a missing secret must not ship a debug-signed APK that users
# on the release key cannot update to. ALLOW_DEBUG_SIGNED=1 copies the debug-signed APK for dry runs.
set -euo pipefail

in=${1:?input apk}
out=${2:?output apk}

if [ -z "${ANDROID_KEYSTORE_PATH:-}" ] || [ ! -s "$ANDROID_KEYSTORE_PATH" ]; then
  if [ "${ALLOW_DEBUG_SIGNED:-}" = 1 ]; then
    echo "No release keystore: leaving the debug signature in place." >&2
    cp "$in" "$out"
    exit 0
  fi
  echo "ANDROID_KEYSTORE_PATH is unset or empty (is the ANDROID_KEYSTORE secret set?)" >&2
  exit 1
fi

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
apksigner=$(find "$sdk/build-tools" -maxdepth 2 -name apksigner | sort -V | tail -1)

# Bazel zipaligns; apksigner replaces the existing v1/v2/v3 signatures and keeps alignment.
"$apksigner" sign \
  --ks "$ANDROID_KEYSTORE_PATH" \
  --ks-key-alias "$ANDROID_KEY_ALIAS" \
  --ks-pass env:ANDROID_STORE_PASSWORD \
  --key-pass env:ANDROID_KEY_PASSWORD \
  --min-sdk-version 26 \
  --out "$out" "$in"
"$apksigner" verify --verbose --min-sdk-version 26 "$out"

# Android refuses an update signed by another key, so a wrong keystore must not ship.
expected=$(cat "$(dirname "$0")/android-release-cert.sha256")
# The line's prefix differs between build-tools versions ("Signer #1", "V2 Signer:").
actual=$("$apksigner" verify --print-certs --min-sdk-version 26 "$out" | sed -n 's/^.*certificate SHA-256 digest: //p' | sort -u)
if [ "$actual" != "$expected" ]; then
  rm -f -- "$out"
  echo "Signed with certificate $actual; installed releases need $expected" >&2
  exit 1
fi
