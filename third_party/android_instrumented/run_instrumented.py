#!/usr/bin/env python3
"""Install an app and its test APK on the connected device and run `am instrument`.

`am instrument` exits 0 even when tests fail, so the verdict comes from parsing its -r output:
it passes only if the run completed, every test finished, none failed and at least one passed.
Usage: run_instrumented.py APP_APK TEST_APK APP_PKG TEST_PKG   (device: ANDROID_SERIAL, or the only one)
       run_instrumented.py --parse FILE                        (verdict for saved output, no device)
Env: INSTRUMENT_CLASS=<class[#method],...> limits the run; INSTRUMENT_ARGS="-e k v ..." adds extras.
"""
import os
import re
import shlex
import subprocess
import sys
import time
from xml.sax.saxutils import quoteattr

CODES = {"0": "ok", "-1": "error", "-2": "failure", "-3": "skipped", "-4": "skipped", "1": "start", "2": "in_progress"}


def parse(text):
    """Return (results, problem): finished tests as [(class, test, status, stack)], and why the run is unsound (or None)."""
    results, cur, key, numtests = [], {}, None, None
    for line in text.splitlines():
        m = re.match(r"INSTRUMENTATION_STATUS: (\w+)=(.*)", line)
        if m:
            key = m.group(1)
            cur[key] = m.group(2)
            continue
        m = re.match(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", line)
        if m:
            status = CODES.get(m.group(1), m.group(1))
            if cur.get("numtests", "").isdigit():
                numtests = int(cur["numtests"])
            if status not in ("start", "in_progress") and "test" in cur:
                results.append((cur.get("class", ""), cur["test"], status, cur.get("stack", "")))
            cur, key = {}, None
            continue
        if key and not line.startswith("INSTRUMENTATION_"):
            cur[key] = cur[key] + "\n" + line
    return results, run_problem(text, len(results), numtests)


def run_problem(text, finished, numtests):
    crash = re.search(r"^INSTRUMENTATION_RESULT: shortMsg=(.*)", text, re.M)
    if crash:
        return "instrumentation crashed: " + crash.group(1)
    if not re.search(r"^INSTRUMENTATION_CODE: -1\s*$", text, re.M):
        return "instrumentation did not finish (no INSTRUMENTATION_CODE: -1)"
    # The runner reports its own crash in the result stream and still exits with code -1.
    tail = text[text.find("\nINSTRUMENTATION_RESULT:") + 1:]
    if "Fatal exception when running tests" in tail:
        return "fatal exception when running tests"
    if finished != (numtests or 0):
        return "%d tests finished, expected numtests=%s" % (finished, numtests)
    # An @AfterClass failure sends no per-test status; only the summary shows it.
    if re.search(r"^FAILURES!!!", tail, re.M):
        return "runner reported FAILURES"
    return None


def verdict(results, problem):
    bad = [r for r in results if r[2] not in ("ok", "skipped")]
    passed = sum(r[2] == "ok" for r in results)
    skipped = sum(r[2] == "skipped" for r in results)
    names = ", ".join("%s#%s" % (c, t) for c, t, _, _ in bad)
    failed = "%d of %d tests failed: %s" % (len(bad), len(results), names) if bad else None
    if problem:
        return 1, "; ".join(filter(None, [problem, failed]))
    if failed:
        return 1, failed
    if not passed:
        return 1, "no tests passed (%d skipped)" % skipped
    return 0, "%d tests passed, %d skipped" % (passed, skipped)


def junit(results, problem=None):
    # A crash or unfinished run has no failing test of its own; without this the report reads green.
    if problem and all(r[2] in ("ok", "skipped") for r in results):
        results = results + [("instrumentation", "run", "error", problem)]
    failures = sum(r[2] not in ("ok", "skipped") for r in results)
    skipped = sum(r[2] == "skipped" for r in results)
    out = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        '<testsuite name="instrumented" tests="%d" failures="%d" skipped="%d">' % (len(results), failures, skipped),
    ]
    for c, t, s, stack in results:
        out.append("<testcase classname=%s name=%s>" % (quoteattr(c), quoteattr(t)))
        if s == "skipped":
            out.append("<skipped/>")
        elif s != "ok":
            out.append("<failure message=%s/>" % quoteattr(stack.splitlines()[0] if stack else s))
        out.append("</testcase>")
    out.append("</testsuite>")
    return "\n".join(out)


def signed_apk(rootpaths):
    """A rule's $(rootpaths) lists every output; the installable one is the signed `<name>.apk`."""
    apks = [p for p in rootpaths.split() if p.endswith(".apk") and not p.endswith("_unsigned.apk")]
    apks = [p for p in apks if not p.endswith("_deployable.apk")] or apks
    if len(apks) != 1:
        sys.exit("expected one signed apk in %r" % rootpaths)
    return apks[0]


def adb(*args, check=True):
    cmd = ["adb"] + list(args)
    print("+", " ".join(cmd), flush=True)
    proc = subprocess.run(cmd, capture_output=True, text=True, errors="replace")
    if check and proc.returncode:
        sys.exit("adb exited %d: %s" % (proc.returncode, (proc.stdout + proc.stderr).strip()))
    return proc


def adb_streaming(*args):
    """Run adb, echoing each line as it arrives so a timed-out test still logs it. Returns (code, output)."""
    cmd = ["adb"] + list(args)
    print("+", " ".join(cmd), flush=True)
    lines = []
    with subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace") as proc:
        for line in proc.stdout:
            print(line, end="", flush=True)
            lines.append(line)
    return proc.returncode, "".join(lines)


HEAP_PINNED = "debug.stelekit.app_heap_pinned"


def getprop(name):
    return adb("shell", "getprop", name, check=False).stdout.strip()


def wait_for_boot():
    deadline = time.time() + 180
    while getprop("sys.boot_completed") != "1":
        if time.time() > deadline:
            sys.exit("the device did not finish booting within 180 s")
        time.sleep(3)


def ensure_app_heap():
    """Restart zygote once per boot on emulators that set the app heap after zygote may have started.

    Every app gets the heap zygote started with. Android 10 and 11 emulator images copy it from the kernel
    command line into dalvik.vm.heapsize in init's `on boot`, which runs after `zygote-start`. When zygote
    wins that race it falls back to 16 MB until the emulator stops, and the runner dies with OutOfMemoryError
    before any test starts. The property reads correctly by then, so it cannot show who won; restarting
    it now that the property is set removes the race.
    """
    if not getprop("ro.kernel.qemu.dalvik.vm.heapsize") or getprop(HEAP_PINNED) == "1":
        return
    adb("root", check=False)
    adb("wait-for-device")
    for _ in range(10):  # adbd restarts as root a moment after `adb root` returns
        if adb("shell", "id", "-u", check=False).stdout.strip() == "0":
            break
        time.sleep(1)
    else:
        print("warning: no root on this device; its apps may have a 16 MB heap", flush=True)
        return
    wait_for_boot()
    # It would stay 1 across the restart; the framework sets it again once it is back.
    adb("shell", "setprop", "sys.boot_completed", "0")
    # When system_server dies, zygote exits and init starts it again. `stop` and `start`, or restarting zygote
    # itself, can start the new system_server before the old one is gone; it then dies and all restarts twice.
    adb("shell", "kill -9 $(pidof system_server)")
    wait_for_boot()
    adb("shell", "setprop", HEAP_PINNED, "1")
    # zygote logs its options: the first boot's lines show who won the race, the last ones what apps get now.
    print(adb("logcat", "-d", "-e", r"option\[[0-9]+\]=-Xmx", check=False).stdout, flush=True)


def main(argv):
    if argv[:1] == ["--parse"]:
        code, msg = verdict(*parse(open(argv[1]).read()))
        print(msg)
        return code
    app_apk, test_apk, app_pkg, test_pkg = argv[:4]
    app_apk, test_apk = signed_apk(app_apk), signed_apk(test_apk)
    adb("wait-for-device")
    ensure_app_heap()
    adb("install", "-r", "-t", app_apk)
    adb("install", "-r", "-t", test_apk)
    extra = shlex.split(os.environ.get("INSTRUMENT_ARGS", ""))
    if os.environ.get("INSTRUMENT_CLASS"):
        extra += ["-e", "class", os.environ["INSTRUMENT_CLASS"]]
    runner = "%s/androidx.test.runner.AndroidJUnitRunner" % test_pkg
    status, text = adb_streaming("shell", "am", "instrument", "-w", "-r", *extra, runner)
    results, problem = parse(text)
    if status:
        last = text.strip().splitlines()[-1:] or [""]
        problem = "; ".join(filter(None, ["adb exited %d: %s" % (status, last[0]), problem]))
    # A crash of the test package's own process fails no test, it only makes ActivityScenario wait it out.
    print(adb("logcat", "-d", "-b", "crash", "-t", "200", check=False).stdout, flush=True)
    # Uninstall after reporting, so a wedged device cannot swallow the report.
    try:
        xml = os.environ.get("XML_OUTPUT_FILE")
        if xml:
            open(xml, "w").write(junit(results, problem))
        code, msg = verdict(results, problem)
        print(msg, flush=True)
    finally:
        adb("uninstall", test_pkg, check=False)
        adb("uninstall", app_pkg, check=False)
    return code


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
