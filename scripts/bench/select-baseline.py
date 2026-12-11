# Prints the newest history file comparable with <head>: same benchEpoch and graphConfig. Prints nothing if none.
# Usage: select-baseline.py <history_dir> <head_file>
import glob, json, os, sys


def key(path):
    with open(path) as fh:
        d = json.load(fh)
    return d.get("benchEpoch"), d.get("graphConfig")


history, head = sys.argv[1], sys.argv[2]
want = key(head)
# File names start with the timestamp.
for f in sorted(glob.glob(os.path.join(history, "*.json")), reverse=True):
    if os.path.realpath(f) == os.path.realpath(head):
        continue
    try:
        if key(f) == want:
            print(f)
            break
    except ValueError:  # skip an unreadable entry rather than fail the job
        continue
