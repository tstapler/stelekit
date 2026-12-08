#!/usr/bin/env bash
# Fails when an APK lacks something the app ships with: a permission or manifest entry, an asset, or a
# native library for any packaged ABI. Library entries vanish silently from a misconfigured build.
# Usage: check-apk-contents.sh <apk> [--print|--release]
#   --print writes the list for android-apk-contents.txt; --release also requires all four ABIs.
set -euo pipefail
export LC_ALL=C
apk=$1
expected="$(dirname "$0")/android-apk-contents.txt"
aapt2=$(ls -d "${ANDROID_HOME:?}"/build-tools/*/aapt2 | sort -V | tail -1)

entries=$(unzip -Z1 "$apk")
manifest=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")
contents() {
  # The name can be any attribute of its element, so track the element rather than the line after it.
  awk '
    $1 == "E:" { want = $2 ~ /^(application|activity|activity-alias|service|receiver|provider|uses-permission|permission|meta-data|uses-feature)$/ }
    want && match($0, /res\/android:name\([^)]*\)="[^"]*"/) {
      name = substr($0, RSTART, RLENGTH); sub(/^[^"]*"/, "", name); sub(/"$/, "", name); print "manifest " name
    }
  ' <<<"$manifest"
  grep '^assets/' <<<"$entries" | grep -v 'empty_asset_generated_by_bazel' | sed 's/^/asset /'
  sed -n 's|^lib/[^/]*/|lib |p' <<<"$entries"
}
actual=$(contents | sort -u)
if [[ ${2:-} == --print ]]; then
  echo "$actual"
  exit
fi

missing=$(comm -23 <(grep -v '^#' "$expected" | sort -u) <(echo "$actual"))
abis=$(sed -n 's|^lib/\([^/]*\)/.*|\1|p' <<<"$entries")
[[ ${2:-} == --release ]] && abis+=$'\narm64-v8a\narmeabi-v7a\nx86\nx86_64'
grep -qx 'classes.dex' <<<"$entries" || missing+=$'\n'"classes.dex"
# Without core library desugaring JGit calls methods Android below 13 does not have, and nothing else fails.
unzip -p "$apk" 'classes*.dex' | grep -ac 'Lj\$/util/stream/DesugarCollectors;' >/dev/null ||
  missing+=$'\n'"core library desugaring (.bazelrc --desugar_java8_libs)"
for abi in $(sort -u <<<"$abis"); do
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
