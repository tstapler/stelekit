#!/usr/bin/env bash
# Phone-readable review sheets of UI variants, for owner approval (see CLAUDE.md "Owner approval of UI/UX").
#   scripts/ui-review.sh <AndroidUnitTestClass> [--columns 1|2]
# The class captures `<set>__<label>-<description>__<condition>.png` only when stelekit.ui.review is set.
# Output is scratch: ${XDG_CACHE_HOME:-~/.cache}/stelekit-ui-review/<class>/, replaced on each run.
set -euo pipefail
cd "$(dirname "$0")/.."

usage() { echo "usage: $0 <AndroidUnitTestClass> [--columns 1|2]" >&2; exit 2; }
[ $# -ge 1 ] || usage
class=$1
shift
columns=2
if [ $# -gt 0 ]; then
  [ $# -eq 2 ] && [ "$1" = --columns ] && [[ $2 == [12] ]] || usage
  columns=$2
fi
python3 -c 'import PIL' 2>/dev/null || { echo "Pillow is required (pip install pillow)" >&2; exit 1; }

# Not under /tmp: Bazel's sandbox gives each test a private /tmp.
out="${XDG_CACHE_HOME:-$HOME/.cache}/stelekit-ui-review/${class##*.}"
rm -rf "$out"
mkdir -p "$out/frames"

scripts/bazel-lowprio.sh test //kmp/src/androidUnitTest/kotlin:android_unit_tests --config=android \
  --test_filter="$class" --nocache_test_results --sandbox_writable_path="$out/frames" \
  --test_arg=--jvm_flag=-Dstelekit.ui.review=true \
  --test_arg=--jvm_flag=-Droborazzi.test.verify=false \
  --test_arg=--jvm_flag=-Droborazzi.test.record=true \
  --test_arg=--jvm_flag=-Droborazzi.output.dir="$out/frames"

python3 scripts/ui-review-compose.py "$out/frames" "$out" --columns "$columns"
