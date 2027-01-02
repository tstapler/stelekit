#!/usr/bin/env bash
# Package the Bazel-built desktop fat jar with jpackage. Run through Bazel so the jar is built first:
#   bazel run //kmp:package_desktop -- --type deb --version 0.127.6 --out /abs/dir
# --type: app-image (any OS) | deb, rpm (Linux) | dmg (macOS) | msi (Windows). Needs a JDK 21+ with jpackage on PATH
# or JAVA_HOME, plus the tools jpackage itself needs (dpkg-deb/fakeroot, rpmbuild, hdiutil, WiX 3 on Windows).
# --variant dev names the app stelekit-dev (own macOS bundle ID), so it installs beside the release.
# The icon is chosen by OS: icon.png (Linux), icon.icns (macOS, --icon-icns), icon.ico (Windows, --icon-ico).
set -euo pipefail

type="" version="" out="" commit="${GIT_COMMIT:-dev}" jar="${DESKTOP_DEPLOY_JAR:-}" icon="${DESKTOP_ICON:-}" icon_icns="" icon_ico="" prebuilt="" variant=""
while [ $# -gt 0 ]; do
  case "$1" in
    --type) type=$2; shift 2 ;;
    --version) version=$2; shift 2 ;;
    --variant) variant=$2; shift 2 ;;
    --out) out=$2; shift 2 ;;
    --commit) commit=$2; shift 2 ;;
    --jar) jar=$2; shift 2 ;;
    --icon) icon=$2; shift 2 ;;
    --icon-icns) icon_icns=$2; shift 2 ;;
    --icon-ico) icon_ico=$2; shift 2 ;;
    --prebuilt-app-image) prebuilt=$2; shift 2 ;;  # wrap an already built (and signed) image, e.g. into a dmg
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done
[ -n "$type" ] && [ -n "$version" ] && [ -n "$out" ] && { [ -n "$jar" ] || [ -n "$prebuilt" ]; } && [ -n "$icon" ] || {
  echo "usage: package-desktop.sh --type T --version X.Y.Z --out DIR [--commit SHA] (jar/icon come from bazel run)" >&2
  exit 2
}
os=$(uname -s)
case "$os" in
  Linux) ostag=linux; case "$type" in app-image|deb|rpm) ;; *) echo "unsupported --type on Linux: $type" >&2; exit 2 ;; esac ;;
  Darwin) ostag=macos; case "$type" in app-image|dmg) ;; *) echo "unsupported --type on macOS: $type" >&2; exit 2 ;; esac
    [ -n "$icon_icns" ] || { echo "--icon-icns required on macOS" >&2; exit 2; }; icon=$icon_icns ;;
  MINGW*|MSYS*|CYGWIN*) ostag=windows; case "$type" in app-image|msi) ;; *) echo "unsupported --type on Windows: $type" >&2; exit 2 ;; esac
    [ -n "$icon_ico" ] || { echo "--icon-ico required on Windows" >&2; exit 2; }; icon=$icon_ico ;;
  *) echo "unsupported OS: $os" >&2; exit 2 ;;
esac
case "$out" in /*) ;; *) echo "--out must be absolute (bazel run changes directory)" >&2; exit 2 ;; esac

version=${version#v}
name=stelekit${variant:+-$variant}
bundle_id=dev.stapler.stelekit${variant:+.$variant}
# jpackage needs MAJOR > 0: 0.x.y ships as 1.x.y package metadata; app.version keeps the public version.
pkg_version=$version
[ "${version%%.*}" != "0" ] || pkg_version="1.${version#*.}"
pkg_version=${pkg_version%%-*}

jpackage=${JAVA_HOME:+$JAVA_HOME/bin/}jpackage
wrap_app_image() { # <app image>: macOS installer around an already built (and signed) image
  "$jpackage" --type "$type" --name "$name" --app-version "$pkg_version" --dest "$out" --app-image "$1" \
    --mac-package-identifier "$bundle_id" --mac-package-name "$name"
}
if [ -n "$prebuilt" ]; then
  mkdir -p "$out"
  wrap_app_image "$prebuilt"
  exit
fi
jdeps=${JAVA_HOME:+$JAVA_HOME/bin/}jdeps

py=$(command -v python3 || command -v python) || { echo "python is required" >&2; exit 1; }
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/input" "$out"
cp "$jar" "$work/input/stelekit.jar"
# The fat jar also carries the Linux Skia natives; drop every native that is not for this OS (python: no zip on Windows).
# macOS and Windows load Skia from beside the jar (-Dskiko.library.path below), as the Gradle release does.
case "$(uname -m)" in arm64|aarch64) arch=arm64 ;; *) arch=x64 ;; esac
"$py" - "$work/input/stelekit.jar" "$ostag" "$arch" <<'PY'
import os, re, sys, zipfile
jar, keep, arch = sys.argv[1:4]
other = re.compile(r"^(lib)?skiko-(linux|macos|windows)-[^/]*$")
beside = {
    "macos": [f"libskiko-macos-{arch}.dylib", f"libskiko-macos-{arch}.dylib.sha256"],
    "windows": ["skiko-windows-x64.dll", "skiko-windows-x64.dll.sha256", "icudtl.dat"],
}.get(keep, [])
tmp = jar + ".tmp"
found = set()
with zipfile.ZipFile(jar) as src, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as dst:
    for i in src.infolist():
        m = other.match(i.filename)
        if i.filename in beside:
            found.add(i.filename)
            with open(os.path.join(os.path.dirname(jar), i.filename), "wb") as f:
                f.write(src.read(i.filename))
        elif not (m and (m.group(2) != keep or beside)):
            dst.writestr(i, src.read(i.filename))
if set(beside) - found:
    sys.exit(f"missing Skia natives in the jar: {sorted(set(beside) - found)}")
os.chmod(jar, 0o644)
os.replace(tmp, jar)
PY

# Runtime image modules: what the fat jar needs (jdeps warns about split packages on stdout, so keep only the
# last line and drop JDK-internal modules jlink cannot resolve), plus the ones found only by reflection/ServiceLoader.
detected=$("$jdeps" --multi-release 21 --ignore-missing-deps --print-module-deps "$work/input/stelekit.jar" 2>"$work/jdeps.err" | tail -1) \
  || { cat "$work/jdeps.err" >&2; echo "jdeps failed (needs a JDK 21+)" >&2; exit 1; }
mods=$(printf '%s' "$detected" | tr ',' '\n' | grep -v '^jdk\.internal\.' | paste -sd, -)
[ -n "$mods" ] || { echo "jdeps found no modules" >&2; exit 1; }
mods="$mods,java.sql,java.logging,java.management,java.net.http,java.xml,jdk.unsupported,jdk.crypto.ec,jdk.zipfs"

args=(
  --name "$name" --app-version "$pkg_version"
  --input "$work/input" --main-jar stelekit.jar --main-class dev.stapler.stelekit.desktop.MainKt
  --icon "$icon" --add-modules "$mods"
  --java-options "-Dapp.version=$version"
  --java-options "-Dapp.gitCommit=$commit"
  --java-options "--add-opens=java.base/java.lang=ALL-UNNAMED"
  --java-options "-Dfile.encoding=UTF-8"
  --java-options "-Xlog:disable -Xlog:all=warning:stderr"  # stdout carries the browser extension's messages
  --java-options "-Dcompose.application.configure.swing.globals=true"  # as the Gradle launcher does
)
case "$type" in
  deb|rpm) args+=(--linux-app-category office --description "Markdown-based outliner and note-taking app") ;;
esac
# jpackage derives deb Depends from the unpacked image; on Linux Skia's native library stays inside the jar.
[ "$type" != deb ] || args+=(--linux-package-deps "libgl1, libfontconfig1, libstdc++6")
[ "$type" != msi ] || args+=(--win-dir-chooser)

# shellcheck disable=SC2016  # the jpackage launcher expands $APPDIR
[ "$ostag" = linux ] || args+=(--java-options '-Dskiko.library.path=$APPDIR')

if [ "$ostag" != macos ]; then
  "$jpackage" --type "$type" --dest "$out" "${args[@]}"
  exit
fi

# macOS: always build the app image first, because Info.plist must be edited before signing and wrapping.
args+=(--mac-package-identifier "$bundle_id" --mac-package-name "$name" --java-options "-Xdock:name=$name")
image_dir=$out
[ "$type" = app-image ] || image_dir="$work/image"
"$jpackage" --type app-image --dest "$image_dir" "${args[@]}"
app="$image_dir/$name.app"
plutil -replace NSSupportsAutomaticGraphicsSwitching -bool true "$app/Contents/Info.plist"
codesign --sign - --force --deep "$app"
[ "$type" = app-image ] || wrap_app_image "$app"
