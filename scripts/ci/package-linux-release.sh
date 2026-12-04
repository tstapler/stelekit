#!/usr/bin/env bash
# Build the Linux release assets (deb, rpm, AppImage) with Bazel + jpackage. Used by release.yml and by
# the "Bazel desktop installers" CI job, so a pull request exercises the same steps as a release.
# usage: package-linux-release.sh <version> <outdir>
# env:   APPIMAGETOOL (required, path to appimagetool), BAZEL_FLAGS (optional, e.g. --config=remote-cache)
set -euo pipefail

version=${1:?version}
out=$(realpath -m "${2:?output directory}")
appimagetool=${APPIMAGETOOL:?path to appimagetool}
cd "$(dirname "$0")/../.."
commit=$(git rev-parse --short=8 HEAD)

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$out"

for type in deb rpm app-image; do
  # shellcheck disable=SC2086  # BAZEL_FLAGS is a list of flags
  bazel run ${BAZEL_FLAGS:-} //kmp:package_desktop -- \
    --type "$type" --version "$version" --commit "$commit" --out "$work/$type"
done

mv "$work"/deb/*.deb "$out/SteleKit-${version}-linux.deb"
# A runner already has these libraries, so a smoke test cannot notice a deb that stopped declaring them.
depends=$(dpkg-deb -f "$out/SteleKit-${version}-linux.deb" Depends)
for lib in libgl1 libfontconfig1 'libstdc++6'; do
  case ", $depends," in *", $lib,"* | *", $lib "*) ;; *) echo "deb does not depend on $lib: $depends" >&2; exit 1 ;; esac
done
mv "$work"/rpm/*.rpm "$out/SteleKit-${version}-linux.rpm"

appdir=$work/AppDir
icons=$appdir/usr/share/icons/hicolor/256x256/apps
mkdir -p "$appdir/usr/share/applications" "$icons"
cp -r "$work"/app-image/stelekit/* "$appdir/usr/"

# More than a few app.classpath= lines overflow jpackage's launcher; the fat jar must stay the only one.
lines=$(grep -c '^app\.classpath=' "$appdir/usr/lib/app/stelekit.cfg")
[ "$lines" -eq 1 ] || { echo "expected 1 app.classpath= line, found $lines" >&2; exit 1; }

cp kmp/src/jvmMain/resources/icons/icon.png "$appdir/stelekit.png"
cp kmp/src/jvmMain/resources/icons/icon.png "$icons/stelekit.png"
printf '%s\n' \
  '[Desktop Entry]' \
  'Name=SteleKit' \
  'Exec=stelekit' \
  'Icon=stelekit' \
  'Type=Application' \
  'Categories=Office;' \
  'Comment=Markdown-based outliner and note-taking app' \
  > "$appdir/stelekit.desktop"
cp "$appdir/stelekit.desktop" "$appdir/usr/share/applications/stelekit.desktop"
# shellcheck disable=SC2016  # written literally into AppRun
printf '%s\n' '#!/bin/bash' 'SELF=$(readlink -f "$0")' 'HERE="${SELF%/*}"' 'exec "$HERE/usr/bin/stelekit" "$@"' \
  > "$appdir/AppRun"
chmod +x "$appdir/AppRun"

APPIMAGE_EXTRACT_AND_RUN=1 ARCH="$(uname -m)" "$appimagetool" "$appdir" "$out/SteleKit-${version}-linux.AppImage"
ls -l "$out"
