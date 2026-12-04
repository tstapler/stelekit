#!/usr/bin/env bash
# Download appimagetool (unless cached) and refuse anything but the pinned binary: the upstream
# "continuous" asset is mutable, and it runs with write access to the release files.
# usage: fetch-appimagetool.sh <dest>
set -euo pipefail

dest=${1:?destination}
sha256=b90f4a8b18967545fda78a445b27680a1642f1ef9488ced28b65398f2be7add2
mkdir -p "$(dirname "$dest")"
[ -f "$dest" ] || wget -q --tries=3 \
  https://github.com/AppImage/AppImageKit/releases/download/continuous/appimagetool-x86_64.AppImage -O "$dest"
echo "$sha256  $dest" | sha256sum -c --quiet - || { rm -f "$dest"; echo "appimagetool does not match the pinned checksum" >&2; exit 1; }
chmod +x "$dest"
