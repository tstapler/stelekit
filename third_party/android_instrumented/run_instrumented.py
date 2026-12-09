#!/usr/bin/env python3
"""Install an app and its test APK on the connected device, run `am instrument`, fail on any failed test.

`am instrument` exits 0 even when tests fail, so the verdict comes from parsing its -r output.
Usage: run_instrumented.py APP_APK TEST_APK APP_PKG TEST_PKG   (device: ANDROID_SERIAL, or the only one)
       run_instrumented.py --parse FILE                        (verdict for saved output, no device)
Env: INSTRUMENT_CLASS=<class[#method],...> limits the run; INSTRUMENT_ARGS="-e k v ..." adds extras.
"""
import os
import re
import shlex
import subprocess
import sys
from xml.sax.saxutils import quoteattr

CODES = {"0": "ok", "-1": "error", "-2": "failure", "-3": "ignored", "1": "start", "2": "in_progress"}


def parse(text):
    """Return (results, crashed): results is [(class, test, status, stack)] for finished tests."""
    results, cur, key, last_test = [], {}, None, None
    for line in text.splitlines():
        m = re.match(r"INSTRUMENTATION_STATUS: (\w+)=(.*)", line)
        if m:
            key = m.group(1)
            cur[key] = m.group(2)
            continue
        m = re.match(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", line)
        if m:
            status = CODES.get(m.group(1), m.group(1))
            if status not in ("start", "in_progress") and "test" in cur:
                results.append((cur.get("class", ""), cur["test"], status, cur.get("stack", "")))
            cur, key = {}, None
            continue
        if key and not line.startswith("INSTRUMENTATION_"):
            cur[key] = cur[key] + "\n" + line
    crashed = "INSTRUMENTATION_RESULT: shortMsg=Process crashed" in text or "INSTRUMENTATION_CODE:" not in text
    return results, crashed


def verdict(results, crashed):
    bad = [r for r in results if r[2] in ("failure", "error")]
    if crashed:
        return 1, "instrumentation did not finish (process crashed or output truncated)"
    if not results:
        return 1, "no tests ran"
    if bad:
        return 1, "%d of %d tests failed: %s" % (len(bad), len(results), ", ".join("%s#%s" % (c, t) for c, t, _, _ in bad))
    return 0, "%d tests passed" % len(results)


def junit(results):
    out = ['<?xml version="1.0" encoding="UTF-8"?>', '<testsuite name="instrumented" tests="%d">' % len(results)]
    for c, t, s, stack in results:
        out.append("<testcase classname=%s name=%s>" % (quoteattr(c), quoteattr(t)))
        if s in ("failure", "error"):
            out.append("<failure message=%s/>" % quoteattr(stack.splitlines()[0] if stack else s))
        elif s == "ignored":
            out.append("<skipped/>")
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
    return subprocess.run(cmd, check=check, capture_output=True, text=True)


def main(argv):
    if argv[:1] == ["--parse"]:
        code, msg = verdict(*parse(open(argv[1]).read()))
        print(msg)
        return code
    app_apk, test_apk, app_pkg, test_pkg = argv[:4]
    app_apk, test_apk = signed_apk(app_apk), signed_apk(test_apk)
    adb("wait-for-device")
    adb("install", "-r", "-t", app_apk)
    adb("install", "-r", "-t", test_apk)
    extra = shlex.split(os.environ.get("INSTRUMENT_ARGS", ""))
    if os.environ.get("INSTRUMENT_CLASS"):
        extra += ["-e", "class", os.environ["INSTRUMENT_CLASS"]]
    runner = "%s/androidx.test.runner.AndroidJUnitRunner" % test_pkg
    proc = adb("shell", "am", "instrument", "-w", "-r", *extra, runner, check=False)
    text = proc.stdout + proc.stderr
    print(text)
    results, crashed = parse(text)
    adb("uninstall", test_pkg, check=False)
    adb("uninstall", app_pkg, check=False)
    xml = os.environ.get("XML_OUTPUT_FILE")
    if xml:
        open(xml, "w").write(junit(results))
    code, msg = verdict(results, crashed)
    print(msg)
    return code


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
