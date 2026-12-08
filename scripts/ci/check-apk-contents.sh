#!/usr/bin/env bash
# Fails when an APK lacks something the app ships with: a permission or manifest entry, an asset, or a
# native library for any packaged ABI. Library entries vanish silently from a misconfigured build.
# Usage: check-apk-contents.sh <apk> [--print]   (--print writes the list for android-apk-contents.txt)
set -euo pipefail
export LC_ALL=C
apk=$1
expected="$(dirname "$0")/android-apk-contents.txt"
aapt2=$(ls -d "${ANDROID_HOME:?}"/build-tools/*/aapt2 | sort -V | tail -1)

entries=$(unzip -Z1 "$apk")
manifest=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")
contents() {
  grep -A2 -E 'E: (activity|activity-alias|service|receiver|provider|uses-permission|permission|meta-data|uses-feature) ' <<<"$manifest" |
    sed -n 's/.*android:name([^)]*)="\([^"]*\)".*/manifest \1/p'
  grep '^assets/' <<<"$entries" | grep -v 'empty_asset_generated_by_bazel' | sed 's/^/asset /'
  sed -n 's|^lib/[^/]*/|lib |p' <<<"$entries"
}
actual=$(contents | sort -u)
if [[ ${2:-} == --print ]]; then
  echo "$actual"
  exit
fi

missing=$(comm -23 <(grep -v '^#' "$expected" | sort -u) <(echo "$actual"))
for abi in $(sed -n 's|^lib/\([^/]*\)/.*|\1|p' <<<"$entries" | sort -u); do
  for lib in $(sed -n 's/^lib //p' "$expected"); do
    grep -qxF "lib/$abi/$lib" <<<"$entries" || missing+=$'\n'"lib/$abi/$lib"
  done
done
if [[ -n ${missing//$'\n'/} ]]; then
  echo "ERROR: $apk is missing:" >&2
  echo "$missing" | sed '/^$/d; s/^/  /' >&2
  echo "If the removal is intended, delete the line from $expected." >&2
  exit 1
fi
echo "APK contents complete: $apk"
