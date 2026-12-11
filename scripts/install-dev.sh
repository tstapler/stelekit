#!/usr/bin/env bash
# Install a local dev build of SteleKit as "stelekit-dev" alongside the release version.
# macOS: ~/Applications/stelekit-dev.app. Linux: ~/.local/opt/stelekit-dev, launcher ~/.local/bin/stelekit-dev
# (STELEKIT_DEV_PREFIX replaces ~/.local). Needs a JDK 21+ with jpackage (JAVA_HOME or PATH).
# The dev build uses the same notes and database as the release version.
#
# Usage: ./scripts/install-dev.sh
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"

os=$(uname -s)
case "$os" in
  Darwin) type=dmg ;;
  Linux) type=app-image ;;
  *) echo "ERROR: unsupported OS: $os" >&2; exit 2 ;;
esac

# jpackage bundles the JDK it runs from, and the app needs 21+.
major() { "$1" --version 2>/dev/null | cut -d. -f1; }
jpackage=${JAVA_HOME:+$JAVA_HOME/bin/}jpackage
if [[ ! "$(major "$jpackage")" -ge 21 ]] 2>/dev/null; then
  [[ "$os" == Darwin ]] && JAVA_HOME=$(/usr/libexec/java_home -v 21+ 2>/dev/null) || JAVA_HOME=""
  if [[ -z "$JAVA_HOME" || ! "$(major "$JAVA_HOME/bin/jpackage")" -ge 21 ]] 2>/dev/null; then
    echo "ERROR: no jpackage from a JDK 21+; set JAVA_HOME" >&2
    exit 1
  fi
  export JAVA_HOME
fi

out=$(mktemp -d)
mnt=""
cleanup() {
  [[ -z "$mnt" ]] || hdiutil detach "$mnt" -quiet || true
  rm -rf "$out"
}
trap cleanup EXIT

echo "==> Building dev $type..."
bazel run //kmp:package_desktop -- --type "$type" --variant dev --out "$out" \
  --version "$(cat version.txt)" --commit "$(git rev-parse --short=8 HEAD)"

if [[ "$os" == Darwin ]]; then
  dmg=("$out"/*.dmg)
  mnt=$(mktemp -d)
  hdiutil attach "${dmg[0]}" -mountpoint "$mnt" -nobrowse -quiet
  mkdir -p ~/Applications
  rm -rf ~/Applications/stelekit-dev.app
  cp -R "$mnt/stelekit-dev.app" ~/Applications/
  xattr -rd com.apple.quarantine ~/Applications/stelekit-dev.app 2>/dev/null || true
  echo "==> Installed: ~/Applications/stelekit-dev.app"
  echo "    Launch: open ~/Applications/stelekit-dev.app"
else
  prefix=${STELEKIT_DEV_PREFIX:-$HOME/.local}
  [[ "$prefix" == /* ]] || prefix="$root/$prefix" # a relative symlink target would dangle
  dest="$prefix/opt/stelekit-dev"
  mkdir -p "$prefix/opt" "$prefix/bin"
  rm -rf "$dest"
  cp -R "$out/stelekit-dev" "$dest"
  ln -sfn "$dest/bin/stelekit-dev" "$prefix/bin/stelekit-dev"
  echo "==> Installed: $dest"
  echo "    Launch: $prefix/bin/stelekit-dev"
fi
