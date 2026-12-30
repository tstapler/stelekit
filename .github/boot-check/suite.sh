#!/usr/bin/env bash
# suite.sh <apk dir>: run both instrumented suites as bazel-ci.yml does, then each class that failed twice more, alone.
# After a crash every class runs alone, because a crash hides the tests that never started.
set -uo pipefail
apks=$1; out=suite-out; mkdir -p "$out"
adb logcat -G 16M; adb logcat -c

run() { # label app-apk test-apk app-pkg test-pkg [class]
  local label=$1 start=$SECONDS; shift
  INSTRUMENT_CLASS=${5:-} XML_OUTPUT_FILE="$PWD/$out/$label.xml" timeout 1500 \
    python3 third_party/android_instrumented/run_instrumented.py "$1" "$2" "$3" "$4" > "$out/$label.txt" 2>&1
  local code=$?
  echo "SUITE $label exit=$code seconds=$((SECONDS - start)) verdict: $(grep -vE '^(INSTRUMENTATION|\+ |\s*$)' "$out/$label.txt" | tail -1)"
}

classes() { # label -> classes to rerun: those with a failure, or "ALL" after a crash or timeout
  python3 - "$out/$1.xml" <<'P'
import sys, xml.etree.ElementTree as ET
try: cases = [c.get("classname") for c in ET.parse(sys.argv[1]).iter("testcase") if c.find("failure") is not None]
except Exception: cases = ["instrumentation"]
print("ALL" if "instrumentation" in cases else "\n".join(sorted(set(cases))))
P
}

suite() { # name source-dir app-apk test-apk app-pkg test-pkg
  local name=$1 src=$2 list n=0 rounds=2; shift 2
  run "$name-whole" "$@"
  list=$(classes "$name-whole")
  if [ "$list" = ALL ]; then
    rounds=1
    list=$(grep -rlE '^\s*@Test' "$src" --include='*.kt' | while read -r f; do echo "$(awk '/^package /{print $2; exit}' "$f").$(basename "$f" .kt)"; done | sort)
  fi
  for c in $list; do
    n=$((n + 1))
    for r in $(seq "$rounds"); do run "$name-alone-${c##*.}-$r" "$@" "$c"; done
  done
}

suite kmp kmp/src/androidInstrumentedTest "$apks/kmp_instrumented_apk.apk" "$apks/kmp_instrumented_apk.apk" dev.stapler.stelekit.test dev.stapler.stelekit.test
suite app androidApp/src/androidTest "$apks/android_app_for_test.apk" "$apks/android_app_instrumented_apk.apk" dev.stapler.stelekit dev.stapler.stelekit.test

adb logcat -d -b crash > "$out/crash.log"
adb logcat -d > "$out/logcat.txt"
adb shell wm size; adb shell wm density
exit 0
