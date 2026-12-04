#!/usr/bin/env bash
# Smoke-test a packaged desktop launcher (installed binary or AppImage): the headless sketch CLI with its
# bundled docs, then a window that stays up for 20 s without logging a class-loading failure.
# usage: smoke-linux-app.sh <launcher>    needs xvfb-run
set -euo pipefail

app=$(realpath "${1:?launcher}")
cd "$(dirname "$0")/../.."
export APPIMAGE_EXTRACT_AND_RUN=1 # AppImages cannot FUSE-mount on CI runners
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

for doc in skill format schema grid-script; do timeout 120 "$app" sketch "$doc" > /dev/null; done
timeout 120 "$app" sketch build docs/reference/sketch-examples/room.spec.json \
  --out "$work/s.v2.json" --render "$work/s.png"
test -s "$work/s.png"

# shellcheck disable=SC2016  # the inner shell expands these
xvfb-run --auto-servernum bash -c '
  # Its own process group: an AppImage runtime does not forward signals to the app it forks.
  setsid "$0" > "$1" 2>&1 & pid=$!
  sleep 20
  kill -0 "$pid" || { cat "$1"; echo "::error::app exited within 20s"; exit 1; }
  kill -- "-$pid"; wait "$pid" || true
  if grep -E "NoClassDefFoundError|ClassNotFoundException|NoSuchMethodError|ExceptionInInitializerError|UnsatisfiedLinkError|Exception in thread" "$1"; then
    echo "::error::app logged a startup failure"; exit 1
  fi' "$app" "$work/gui.log"
