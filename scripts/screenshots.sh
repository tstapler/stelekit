#!/usr/bin/env bash
# Reference screenshots for the Android UI tests. `bazel test` already compares against them; this is
# for changing them on purpose.
#   scripts/screenshots.sh record    re-render every image; review the changes with git diff
# It never deletes: an image no test produces any more is reported for `git rm`.
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/.."

[ "${1:-}" = record ] || { echo "usage: $0 record [bazel flags]" >&2; exit 2; }
shift

images=kmp/src/androidUnitTest/snapshots/images
out=$(mktemp -d "${TMPDIR:-/tmp}/stelekit-screenshots.XXXXXX")
mkdir -p "$images"
# Kept when something fails, so a run is not lost to one flaky test.
trap '[ $? -eq 0 ] || echo "Nothing copied. Images from this run are in $out" >&2' EXIT

bazel test //kmp/src/androidUnitTest/kotlin:android_unit_tests --config=android --nocache_test_results \
  --sandbox_writable_path="$out" \
  --test_arg=--jvm_flag=-Droborazzi.test.verify=false \
  --test_arg=--jvm_flag=-Droborazzi.test.record=true \
  --test_arg=--jvm_flag=-Droborazzi.output.dir="$out" \
  "$@"

cp "$out"/*.png "$images"/
stale=$(comm -23 \
  <(cd "$images" && find . -name '*.png' | sort) \
  <(cd "$out" && find . -name '*.png' | sort))
# Extra flags may filter the run, which would make every unrendered image look unused.
if [ -n "$stale" ] && [ "$#" -eq 0 ]; then
  echo "No test produces these any more (git rm them from $images):"
  echo "$stale"
fi
rm -f "$out"/*.png && rmdir "$out"
git status --short -- "$images"
