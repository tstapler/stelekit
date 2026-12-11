#!/usr/bin/env bash
# Run the desktop app from source against scratch data. With ibazel on PATH it rebuilds and restarts on every save.
# Every run records a JFR profile in kmp/build/profiles; scripts/convert-jfr.sh runs on exit, Ctrl+C included.
# Extra arguments go to the app, e.g. ./dev.sh --jvm_flag=-Dskiko.fps.enabled=true
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$root"

# Never the real database or notes: a second instance on them contends for the same SQLite file.
data="$root/kmp/build/devData"
graph="$root/kmp/build/devGraph"
mkdir -p "$data"
if [[ ! -d "$graph" ]]; then
  if [[ -d "$HOME/Documents/stelekit" ]]; then
    echo "Seeding dev graph from $HOME/Documents/stelekit"
    rm -rf "$graph.tmp" # left by an interrupted copy
    # -L: copy what symlinks point at, so a dev run cannot write through one into the real notes.
    cp -RL "$HOME/Documents/stelekit" "$graph.tmp"
    mv "$graph.tmp" "$graph"
  else
    mkdir -p "$graph"
  fi
fi

runner=bazel
if command -v ibazel >/dev/null; then
  runner=ibazel
else
  echo "ibazel not found: running once, without restart on save (https://github.com/bazelbuild/bazel-watcher)"
fi
profiles="$root/kmp/build/profiles"
mkdir -p "$profiles"
jfr="$profiles/run-$(date +%Y-%m-%d_%H-%M-%S).jfr"
# disk=true writes chunks continuously, so the data survives SIGKILL.
flags=("--jvm_flag=-XX:StartFlightRecording=filename=$jfr,settings=profile,disk=true,dumponexit=true")
for lib in /home/linuxbrew/.linuxbrew/lib/libasyncProfiler.so /usr/local/lib/libasyncProfiler.so \
  /opt/homebrew/lib/libasyncProfiler.so /opt/homebrew/lib/libasyncProfiler.dylib \
  "$HOME"/.local/share/JetBrains/Toolbox/apps/intellij-idea-{ultimate,ce}/lib/async-profiler/amd64/libasyncProfiler.so; do
  if [[ -f "$lib" ]]; then
    # Wall-clock sampling also sees DB waits, IO blocks and lock contention.
    flags+=("--jvm_flag=-agentpath:$lib=start,event=wall,jfrsync=profile")
    break
  fi
done

trap : INT # Ctrl+C stops the app; the script goes on to convert the profile.
status=0
"$runner" run //kmp:desktop_app -- \
  "${flags[@]}" \
  "--jvm_flag=-Dstelekit.devDataDir=$data" \
  "--jvm_flag=-Dstelekit.devGraphPath=$graph" \
  "--jvm_flag=-Dapp.version=$(cat version.txt)" \
  "$@" || status=$?
scripts/convert-jfr.sh || true
exit "$status"
