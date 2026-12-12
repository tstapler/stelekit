#!/usr/bin/env bash
# Runs the Kotlin/Native test binary (//kmp/ios:kmp_tests, built with --config=ios-x64 or ios-sim) on a
# fresh iOS simulator. macOS only. Extra arguments go to the test runner, e.g. --ktest_filter=Foo*.
#   scripts/ci/run-ios-tests.sh bazel-bin/kmp/ios/kmp_tests.kexe --ktest_filter='dev.stapler.stelekit.transfer.*'
set -euo pipefail
kexe=${1:?usage: run-ios-tests.sh <kmp_tests.kexe> [test runner args]}
shift

# The runner image ships ready-made simulators; creating one by hand picks incompatible type/runtime pairs
# ("Incompatible device"). Take the newest available iPhone.
udid=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
found = [(runtime, d["udid"]) for runtime, ds in json.load(sys.stdin)["devices"].items()
         if "iOS" in runtime for d in ds if d["name"].startswith("iPhone")]
print(sorted(found)[-1][1])')
trap 'xcrun simctl shutdown "$udid" || true' EXIT
echo "simulator $udid"

xcrun simctl boot "$udid"
xcrun simctl bootstatus "$udid" -b >/dev/null
# The binary runs on the host's kernel with the simulator's runtime and its own HOME.
xcrun simctl spawn "$udid" "$(cd "$(dirname "$kexe")" && pwd)/$(basename "$kexe")" "$@"
