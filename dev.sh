#!/usr/bin/env bash
# Run the desktop app from source against scratch data. With ibazel on PATH it rebuilds and restarts on every save.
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
exec "$runner" run //kmp:desktop_app -- \
  "--jvm_flag=-Dstelekit.devDataDir=$data" \
  "--jvm_flag=-Dstelekit.devGraphPath=$graph" \
  "--jvm_flag=-Dapp.version=$(cat version.txt)" \
  "$@"
