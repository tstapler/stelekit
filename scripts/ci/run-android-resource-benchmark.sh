#!/usr/bin/env bash
# Runs the annotation resource benchmark classes in ONE batched instrumentation run, inside an
# already-booted emulator (android-emulator-runner executes each script line separately, so the
# conditional logic lives here). Appends the tagged logcat to /tmp/android-bench-logcat.txt for
# scripts/android-benchmark-summarize.py.
#
#   RUN_RESOURCE=true|false  skip everything when false (PR touched nothing relevant)
#   EXPECTED_RAM_MB          the AVD ram-size, so the probe can tag an invalid device
#   ANNOTATE_MUTATION        optional mutation flag name (workflow_dispatch proof runs)
#   BAZEL_FLAGS              extra bazel flags (CI: --config=remote-cache)
set -euo pipefail

cd "$(dirname "$0")/../.."

if [ "${RUN_RESOURCE:-true}" != "true" ]; then
  echo "run-android-resource-benchmark: out of scope for this change, skipping"
  exit 0
fi

classes=(
  dev.stapler.stelekit.performance.annotation.LibraryScrollSwitchResourceTest
  dev.stapler.stelekit.performance.annotation.AnnotationLifecycleResourceTest
  dev.stapler.stelekit.performance.sketch.SketchCanvasBenchmarkTest
  dev.stapler.stelekit.performance.probe.ResourceProbeSelfTest
  dev.stapler.stelekit.performance.probe.FixtureGraphSmokeTest
  dev.stapler.stelekit.LoupeAlignmentE2ETest
)
class_list=$(IFS=,; echo "${classes[*]}")

args=""
if [ -n "${EXPECTED_RAM_MB:-}" ]; then args+=" -e expectedRamMb $EXPECTED_RAM_MB"; fi
if [ -n "${ANNOTATE_MUTATION:-}" ]; then args+=" -e annotateMutation $ANNOTATE_MUTATION"; fi

adb logcat -c || true
status=0
# shellcheck disable=SC2086  # BAZEL_FLAGS is a list of flags
bazel test --config=android-device ${BAZEL_FLAGS:-} --test_timeout=1800 \
  --test_env=INSTRUMENT_CLASS="$class_list" --test_env=INSTRUMENT_ARGS="$args" \
  //kmp/src/androidInstrumentedTest/kotlin:kmp_instrumented_tests || status=$?
adb logcat -d -s ANDROID_RESOURCE:I >> /tmp/android-bench-logcat.txt || true
exit "$status"
