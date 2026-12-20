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


MIN_HEAP_MB = 256
HEALED_HEAP = "512m"


def heap_mb(prop):
    """dalvik.vm.heapsize as MB; unset (zygote then falls back to a 16 MB limit) is 0."""
    m = re.fullmatch(r"(\d+)([mMgG]?)", prop.strip())
    if not m:
        return 0
    return int(m.group(1)) * (1024 if m.group(2).lower() == "g" else 1)


def device_heap_mb():
    return heap_mb(adb("shell", "getprop", "dalvik.vm.heapsize", check=False).stdout)


def ensure_app_heap():
    """Restart the framework with a sane app heap if the emulator booted without one.

    A boot with dalvik.vm.heapsize unset gives every app a 16 MB heap, so the runner dies with
    OutOfMemoryError before any test starts, on every retry (the state lives until the emulator stops).
    """
    if device_heap_mb() >= MIN_HEAP_MB:
        return
    print("dalvik.vm.heapsize is too small; restarting the framework with %s" % HEALED_HEAP, flush=True)
    adb("root", check=False)
    adb("wait-for-device")
    for _ in range(10):  # adbd restarts as root a moment after `adb root` returns
        if adb("shell", "id", "-u", check=False).stdout.strip() == "0":
            break
        time.sleep(1)
    else:
        print("warning: no root on this device; leaving its heap as is", flush=True)
        return
    adb("shell", "setprop", "dalvik.vm.heapsize", HEALED_HEAP)
    adb("shell", "stop")
    adb("shell", "start")
    # sys.boot_completed stays 1 across a framework restart; the package service is the readiness signal.
    deadline = time.time() + 180
    while time.time() < deadline:
        time.sleep(3)
        if adb("shell", "pm", "path", "android", check=False).stdout.startswith("package:"):
            break
    else:
        sys.exit("the framework did not come back within 180 s of the restart")
    if device_heap_mb() < MIN_HEAP_MB:
        sys.exit("app heap is still below %d MB after restarting the framework" % MIN_HEAP_MB)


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
