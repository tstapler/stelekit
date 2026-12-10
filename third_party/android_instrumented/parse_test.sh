#!/bin/bash
# The verdict must follow the instrument output, not am's exit code.
set -u
run=third_party/android_instrumented/run_instrumented.py
d=third_party/android_instrumented/testdata
python3 "$run" --parse "$d/pass.txt" || { echo "pass.txt should pass"; exit 1; }
python3 "$run" --parse "$d/fail.txt" && { echo "fail.txt should fail"; exit 1; }
python3 "$run" --parse "$d/crash.txt" && { echo "crash.txt should fail"; exit 1; }
echo ok
