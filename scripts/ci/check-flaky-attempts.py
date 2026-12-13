#!/usr/bin/env python3
"""Annotate every test case that failed an attempt Bazel then retried (--flaky_test_attempts).

A retry may absorb emulator noise, but not a resource budget: a failed case whose class matches a
STRICT pattern fails the job even though the retry passed. Usage: check-flaky-attempts.py <testlogs-dir>...
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

# Heap and resource budgets must hold on every attempt (AssetPipelineHeapGateTest, *ResourceTest).
# Timing-ratio probes such as SketchCanvasBenchmarkTest are noisy and only warn.
STRICT = re.compile(r"HeapGate|ResourceTest")


def failed_cases(path):
    for case in ET.parse(path).iter("testcase"):
        if case.find("failure") is not None or case.find("error") is not None:
            yield f"{case.get('classname')}.{case.get('name')}"


def main(dirs):
    strict = []
    for d in dirs:
        for attempt in sorted(glob.glob(os.path.join(d, "test_attempts", "attempt_*.xml"))):
            for case in failed_cases(attempt):
                print(f"::warning::FLAKY {case} failed {os.path.basename(attempt)} and passed on retry")
                if STRICT.search(case):
                    strict.append(case)
    if strict:
        print("::error::resource-gate tests must pass on the first attempt: " + ", ".join(strict))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
