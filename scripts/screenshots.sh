#!/usr/bin/env bash
# Reference screenshots for the UI tests. `bazel test` already compares against them; this is for
# changing them on purpose.
#   scripts/screenshots.sh record [android|desktop] [bazel flags]
# Both suites by default; Android only on a non-Linux host, where the desktop references cannot be rendered.
# Re-renders every image; review the changes with git diff. It never deletes: an image no test
# produces any more is reported for `git rm`.
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$0")/.."

[ "${1:-}" = record ] || { echo "usage: $0 record [android|desktop] [bazel flags]" >&2; exit 2; }
shift
case "${1:-}" in
  android|desktop) suites=("$1"); shift ;;
  ""|-*) suites=(android); [ "$(uname)" != Linux ] || suites+=(desktop) ;;
  *) echo "unknown suite '$1' (android or desktop)" >&2; exit 2 ;;
esac

# Copies the recorded images over the references and reports references nothing rendered.
publish() {
  local out=$1 images=$2 extra_flags=$3 stale
  if [ -z "$(find "$out" -name '*.png' -print -quit)" ]; then
    echo "The run produced no images." >&2
    return 1
  fi
  # The gallery's contact sheet (index.html) is not a reference.
  (cd "$out" && find . -name '*.png' | sort) | while read -r image; do
    mkdir -p "$images/$(dirname "$image")"
    cp "$out/$image" "$images/$image"
  done
  stale=$(comm -23 \
    <(cd "$images" && find . -name '*.png' | sort) \
    <(cd "$out" && find . -name '*.png' | sort))
  # Extra flags may filter the run, which would make every unrendered image look unused.
  if [ -n "$stale" ] && [ "$extra_flags" -eq 0 ]; then
    echo "No test produces these any more (git rm them from $images):"
    echo "$stale"
  fi
}

# Only what a run writes; anything else is left in place.
remove_run_dir() {
  find "$1" -type f \( -name '*.png' -o -name index.html \) -delete
  find "$1" -depth -type d -empty -delete
}

record() {
  local suite=$1 target images out
  shift
  local flags=()
  if [ "$suite" = android ]; then
    target=//kmp/src/androidUnitTest/kotlin:android_unit_tests
    images=kmp/src/androidUnitTest/snapshots/images
    flags=(--config=android)
  else
    target=//kmp/src/jvmTest/kotlin:jvm_screenshot_tests
    images=kmp/src/jvmTest/snapshots/images
  fi
  # Not under /tmp: Bazel's sandbox gives each test a private /tmp, so nothing written there survives.
  mkdir -p "${XDG_CACHE_HOME:-$HOME/.cache}"
  out=$(mktemp -d "${XDG_CACHE_HOME:-$HOME/.cache}/stelekit-screenshots.XXXXXX")
  mkdir -p "$images"
  # Kept when something fails, so a run is not lost to one flaky test.
  trap "echo 'Nothing copied for $suite. Images from this run are in $out' >&2" EXIT

  bazel test "$target" ${flags[@]+"${flags[@]}"} --nocache_test_results \
    --sandbox_writable_path="$out" \
    --test_arg=--jvm_flag=-Droborazzi.test.verify=false \
    --test_arg=--jvm_flag=-Droborazzi.test.record=true \
    --test_arg=--jvm_flag=-Droborazzi.output.dir="$out" \
    "$@"

  publish "$out" "$images" "$#"
  trap - EXIT
  remove_run_dir "$out"
  # Not `head`: it closes the pipe early and pipefail turns git's SIGPIPE into a failed script.
  git status --short -- "$images" | sed -n 1,40p
}

for suite in "${suites[@]}"; do
  record "$suite" "$@"
done
