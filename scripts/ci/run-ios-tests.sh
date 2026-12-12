#!/usr/bin/env bash
# Runs the Kotlin/Native test binary (//kmp/ios:kmp_tests, built with --config=ios-x64 or ios-sim) on a
# fresh iOS simulator. macOS only. Extra arguments go to the test runner, e.g. --ktest_filter=Foo*.
#   scripts/ci/run-ios-tests.sh bazel-bin/kmp/ios/kmp_tests.kexe --ktest_filter='dev.stapler.stelekit.transfer.*'
set -euo pipefail
kexe=${1:?usage: run-ios-tests.sh <kmp_tests.kexe> [test runner args]}
shift

runtime=$(xcrun simctl list runtimes available -j | python3 -c '
import json, sys
runtimes = [r for r in json.load(sys.stdin)["runtimes"] if r["identifier"].split(".")[-1].startswith("iOS")]
print(runtimes[-1]["identifier"])')
devicetype=$(xcrun simctl list devicetypes -j | python3 -c '
import json, sys
types = [t for t in json.load(sys.stdin)["devicetypes"] if "iPhone" in t["name"]]
print(types[-1]["identifier"])')
udid=$(xcrun simctl create stelekit-tests "$devicetype" "$runtime")
trap 'xcrun simctl shutdown "$udid" || true; xcrun simctl delete "$udid" || true' EXIT
echo "simulator $udid: $devicetype on $runtime"

xcrun simctl boot "$udid"
xcrun simctl bootstatus "$udid" -b >/dev/null
# The binary runs on the host's kernel with the simulator's runtime and its own HOME.
xcrun simctl spawn "$udid" "$(cd "$(dirname "$kexe")" && pwd)/$(basename "$kexe")" "$@"
