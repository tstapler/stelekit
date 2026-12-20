# Writes benchmarks/history/<ts>_<sha>.json. Usage: gen-benchmark-summary.py <repo_root> <reports_dir>
import sys, json, os, subprocess, datetime, collections

# Bump when a harness change makes numbers incomparable with older history; PR baselines never cross epochs.
# 2: the synthetic graph is really loaded. Entries without the field timed an empty load (Gradle, ~2 ms).
BENCH_EPOCH = 2

root_dir = sys.argv[1]
reports_dir = sys.argv[2]

data = {}
for name in ["benchmark-load", "benchmark-jank"]:
    f = os.path.join(reports_dir, f"{name}.json")
    if os.path.exists(f):
        with open(f) as fh: data.update(json.load(fh))

def parse_collapsed_stacks(filepath, top_n=10):
    frame_counts = collections.Counter()
    total = 0
    with open(filepath) as f:
        for line in f:
            line = line.strip()
            if not line: continue
            parts = line.rsplit(" ", 1)
            if len(parts) == 2:
                stack, count_str = parts
                try: count = int(count_str)
                except ValueError: continue
                leaf = stack.split(";")[-1]
                frame_counts[leaf] += count
                total += count
    result = []
    if total > 0:
        for frame, count in frame_counts.most_common(top_n):
            result.append({"frame": frame, "samples": count, "pct": round(count * 100.0 / total, 1)})
    return result

hotspots = []
alloc_collapsed = os.path.join(reports_dir, "graph-load-alloc.collapsed")
if os.path.exists(alloc_collapsed):
    hotspots = parse_collapsed_stacks(alloc_collapsed)

cpu_hotspots = []
cpu_collapsed_file = os.path.join(reports_dir, "graph-load-cpu.collapsed")
if os.path.exists(cpu_collapsed_file):
    cpu_hotspots = parse_collapsed_stacks(cpu_collapsed_file)

query_stats = []
qs_file = os.path.join(reports_dir, "benchmark-query-stats.json")
if os.path.exists(qs_file):
    try:
        with open(qs_file) as fh: query_stats = json.load(fh)
    except Exception: pass

try:
    sha = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=root_dir).decode().strip()
except Exception:
    sha = "unknown"
try:
    branch = subprocess.check_output(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=root_dir).decode().strip()
except Exception:
    branch = "unknown"

now = datetime.datetime.now(datetime.timezone.utc)
timestamp = now.strftime("%Y-%m-%d %H:%M:%S UTC")
file_slug = now.strftime("%Y-%m-%d_%Hh%Mm%Ss")

summary = {"timestamp": timestamp, "gitSha": sha, "branch": branch, "benchEpoch": BENCH_EPOCH}
summary.update(data)
summary["allocHotspots"] = hotspots
summary["cpuHotspots"] = cpu_hotspots
summary["queryStats"] = query_stats

history_dir = os.path.join(root_dir, "benchmarks", "history")
os.makedirs(history_dir, exist_ok=True)
out_file = os.path.join(history_dir, f"{file_slug}_{sha}.json")
with open(out_file, "w") as f:
    json.dump(summary, f, indent=2)
print(out_file)
