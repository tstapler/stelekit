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
      "getprop dalvik.vm.heapsize") echo 512m; exit 0 ;;
      "getprop ro.kernel.qemu.dalvik.vm.heapsize") case "$FAKE" in late_heap*) echo 512m ;; esac; exit 0 ;;
      "getprop sys.boot_completed") cat "$ADBLOG.booted" 2>/dev/null || echo 1; exit 0 ;;
      "getprop debug.stelekit.app_heap_pinned") cat "$ADBLOG.pinned" 2>/dev/null; exit 0 ;;
      "id -u") echo 0; exit 0 ;;
      "setprop sys.boot_completed") echo "$4" > "$ADBLOG.booted"; echo "booted=$4" >> "$ADBLOG"; exit 0 ;;
      "setprop debug.stelekit.app_heap_pinned") echo "$4" > "$ADBLOG.pinned"; echo "pinned=$4" >> "$ADBLOG"; exit 0 ;;
      "setprop ctl.restart") echo "restart=$4" >> "$ADBLOG"
        [ "$FAKE" = late_heap ] && { echo 1 > "$ADBLOG.booted"; touch "$ADBLOG.restarted"; }
        exit 0 ;;
    esac
    case "$FAKE" in
      hang) echo "INSTRUMENTATION_STATUS: test=slow"; exec sleep 30 ;;
      adb_dies) cat "$FIXTURE"; echo "adb: device offline" >&2; exit 1 ;;
      late_heap*) [ -e "$ADBLOG.restarted" ] || FIXTURE=$CRASH; cat "$FIXTURE" ;;
      *) cat "$FIXTURE" ;;
    esac ;;
esac
exit 0
ADB
chmod +x "$tmp/adb"
export ADBLOG="$tmp/adb.log" PATH="$tmp:$PATH" XML_OUTPUT_FILE="$tmp/test.xml" FIXTURE="$d/skips.txt" CRASH="$d/crash.txt"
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

# An emulator whose init may set the heap after zygote started crashes every run (a fine-looking property included)
# until zygote restarts. That happens once per boot, before the tests install.
forget_boot() { rm -f "$ADBLOG" "$ADBLOG.booted" "$ADBLOG.pinned" "$ADBLOG.restarted"; }
forget_boot
device ok; [[ ! -e "$ADBLOG" ]] || fail "a device without the race must not be restarted: $(cat "$ADBLOG")"
device late_heap || fail "late heap should be pinned: $(cat "$tmp/out")"
[[ $(tr '\n' ' ' < "$ADBLOG") == "root booted=0 restart=zygote pinned=1 " ]] || fail "restart sequence: $(cat "$ADBLOG")"
[[ $(grep -m1 -E '^\+ adb (install|shell setprop ctl)' "$tmp/out") == '+ adb shell setprop ctl.restart zygote' ]] || fail "installed before the restart"
device late_heap || fail "second run on the same boot should pass: $(cat "$tmp/out")"
[[ $(grep -c '^restart' "$ADBLOG") == 1 ]] || fail "restarted twice in one boot: $(cat "$ADBLOG")"
forget_boot
device late_heap_never_back 5 && fail "a framework that does not come back should not pass"
grep -q '^+ adb install' "$tmp/out" && fail "installed before the framework was back: $(cat "$tmp/out")"

[[ $fails == 0 ]] && echo ok
exit $fails
