#!/bin/bash
# The verdict must follow the instrument output, not am's exit code.
set -u
run=$PWD/third_party/android_instrumented/run_instrumented.py
d=$PWD/third_party/android_instrumented/testdata
fails=0
fail() { echo "FAIL: $*"; fails=1; }

# expect FIXTURE EXIT_CODE MESSAGE_SUBSTRING
expect() {
  out=$(python3 "$run" --parse "$d/$1.txt"); code=$?
  [[ $code == "$2" && $out == *"$3"* ]] || fail "$1: want exit $2 '$3', got exit $code '$out'"
}
expect pass 0 "1 tests passed, 0 skipped"
expect fail 1 "1 of 1 tests failed: a.B#bad1"
expect crash 1 "instrumentation crashed: Process crashed."
expect skips 0 "1 tests passed, 2 skipped"
expect all_skipped 1 "no tests passed (2 skipped)"
expect crash_exception 1 "instrumentation crashed: java.lang.IllegalStateException"
expect bad_code 1 "no INSTRUMENTATION_CODE: -1"
expect unfinished 1 "1 tests finished, expected numtests=2"
expect fatal 1 "fatal exception when running tests"
expect afterclass 1 "runner reported FAILURES"

# Without "external" Bazel may replay a cached device result.
grep -q 'tags = \["manual",.*"external"' "$PWD/third_party/android_instrumented/defs.bzl" || fail 'defs.bzl: missing "external" tag'

# The device path, against a fake adb.
tmp=${TEST_TMPDIR:-$(mktemp -d)}
cat > "$tmp/adb" <<'ADB'
#!/bin/sh
case "$1" in
  root) echo root >> "$ADBLOG" ;;
  install) [ "$FAKE" = install_fails ] && { echo "Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]" >&2; exit 1; } ;;
  shell)
    case "$2 $3" in
      "getprop dalvik.vm.heapsize") [ "$FAKE" = heap_unset ] && [ ! -e "$ADBLOG.healed" ] && exit 0
        [ "$FAKE" = heap_stuck ] && exit 0
        echo 512m; exit 0 ;;
      "id -u") echo 0; exit 0 ;;
      "pm path") echo package:/system/framework/framework-res.apk; exit 0 ;;
      "setprop dalvik.vm.heapsize") echo "setprop $4" >> "$ADBLOG"; touch "$ADBLOG.healed"; exit 0 ;;
      "stop "|"start ") echo "$2" >> "$ADBLOG"; exit 0 ;;
    esac
    case "$FAKE" in
      hang) echo "INSTRUMENTATION_STATUS: test=slow"; exec sleep 30 ;;
      adb_dies) cat "$FIXTURE"; echo "adb: device offline" >&2; exit 1 ;;
      *) cat "$FIXTURE" ;;
    esac ;;
esac
exit 0
ADB
chmod +x "$tmp/adb"
export ADBLOG="$tmp/adb.log" PATH="$tmp:$PATH" XML_OUTPUT_FILE="$tmp/test.xml" FIXTURE="$d/skips.txt"
device() { FAKE=$1 timeout "${2:-20}" python3 "$run" app.apk test.apk app.pkg test.pkg > "$tmp/out" 2>&1; }

device ok || fail "fake run should pass: $(cat "$tmp/out")"
grep -q 'tests="3" failures="0" skipped="2"' "$tmp/test.xml" || fail "XML counts: $(cat "$tmp/test.xml")"
[[ $(grep -c '<skipped/>' "$tmp/test.xml") == 2 ]] || fail "XML should mark 2 testcases skipped"

FIXTURE="$d/fail.txt" device ok && fail "failing run should fail"
grep -q 'failures="1" skipped="0"' "$tmp/test.xml" || fail "XML failure count: $(cat "$tmp/test.xml")"

FIXTURE="$d/crash.txt" device adb_dies
grep -q 'classname="instrumentation" name="run"' "$tmp/test.xml" || fail "crash missing from XML: $(cat "$tmp/test.xml")"
grep -q 'adb exited 1: .*instrumentation crashed' "$tmp/out" || fail "crash reason lost: $(cat "$tmp/out")"

# adb's own output is captured, so assert on the "+ adb" trace: both packages, after the verdict.
uninstalls_after() { [[ $(sed -n "/$1/,\$p" "$tmp/out" | grep -c '^+ adb uninstall') == 2 ]]; }
device ok
uninstalls_after 'tests passed' || fail "cleanup after a pass: $(cat "$tmp/out")"
XML_OUTPUT_FILE="$tmp/no/such/dir.xml" device ok && fail "unwritable XML should fail"
uninstalls_after '+ adb shell' || fail "cleanup skipped when the report fails: $(cat "$tmp/out")"

device install_fails && fail "install failure should fail"
grep -q INSTALL_FAILED_INSUFFICIENT_STORAGE "$tmp/out" || fail "adb stderr lost: $(cat "$tmp/out")"

device adb_dies && fail "adb failure during instrument should fail"
grep -q 'adb exited 1: adb: device offline' "$tmp/out" || fail "adb error not reported: $(cat "$tmp/out")"

# Killed mid-run, as on a Bazel timeout: what was already printed must be in the log.
device hang 3 && fail "hung run should not pass"
grep -q '^INSTRUMENTATION_STATUS: test=slow' "$tmp/out" || fail "output not streamed: $(cat "$tmp/out")"

# An emulator that booted without dalvik.vm.heapsize is restarted with one before the tests install.
rm -f "$ADBLOG" "$ADBLOG.healed"
device ok; [[ ! -e "$ADBLOG" ]] || fail "healthy heap must not restart the framework: $(cat "$ADBLOG")"
device heap_unset || fail "unset heap should be healed: $(cat "$tmp/out")"
[[ $(tr '\n' ' ' < "$ADBLOG") == "root setprop 512m stop start " ]] || fail "heal sequence: $(cat "$ADBLOG")"
device heap_stuck 60 && fail "a heap that stays unset should fail"
grep -q 'still below' "$tmp/out" || fail "stuck heap not reported: $(cat "$tmp/out")"

[[ $fails == 0 ]] && echo ok
exit $fails
