#!/usr/bin/env python3
"""Print, for the job log, every failed test with its stack, the crash buffer, and per-test times from logcat."""
import datetime, glob, re, sys

out = sys.argv[1]
sys.path.insert(0, "third_party/android_instrumented")
import run_instrumented as r

for path in sorted(glob.glob(out + "/*.txt")):
    if path.endswith("logcat.txt"):
        continue
    label = path.split("/")[-1][:-4]
    text = open(path, errors="replace").read()
    results, problem = r.parse(text)
    if problem:
        print("PROBLEM %s: %s" % (label, problem))
        for line in text.splitlines()[-25:]:
            print("  | " + line[:300])
    for c, t, s, stack in results:
        if s != "ok":
            print("CASE %s %s %s#%s" % (label, s, c, t))
            for line in stack.splitlines()[:22 if s != "skipped" else 2]:
                print("  | " + line[:400])

print("== crash buffer")
print(open(out + "/crash.log", errors="replace").read()[-12000:])

began = {}
for line in open(out + "/logcat.txt", errors="replace"):
    m = re.match(r"(\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}).*TestRunner: (started|finished): (\w+)\((\S+)\)", line)
    if not m:
        continue
    at = datetime.datetime.strptime("2026-" + m.group(1), "%Y-%m-%d %H:%M:%S.%f")
    key = (m.group(4), m.group(3))
    if m.group(2) == "started":
        began[key] = at
    elif key in began:
        print("TIME %.1f %s#%s" % ((at - began.pop(key)).total_seconds(), *key))
