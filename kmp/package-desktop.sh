#!/usr/bin/env bash
# Package the Bazel-built desktop fat jar with jpackage (Linux; macOS and Windows still use Gradle). Run through Bazel so the jar is built first:
#   bazel run //kmp:package_desktop -- --type deb --version 0.127.6 --out /abs/dir
# --type: app-image | deb | rpm. Needs a JDK 21+ with jpackage on PATH or JAVA_HOME, plus the native tools
# jpackage itself needs (dpkg-deb/fakeroot, rpmbuild).
set -euo pipefail

type="" version="" out="" commit="${GIT_COMMIT:-dev}" jar="${DESKTOP_DEPLOY_JAR:-}" icon="${DESKTOP_ICON:-}"
while [ $# -gt 0 ]; do
  case "$1" in
    --type) type=$2; shift 2 ;;
    --version) version=$2; shift 2 ;;
    --out) out=$2; shift 2 ;;
    --commit) commit=$2; shift 2 ;;
    --jar) jar=$2; shift 2 ;;
    --icon) icon=$2; shift 2 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done
[ -n "$type" ] && [ -n "$version" ] && [ -n "$out" ] && [ -n "$jar" ] && [ -n "$icon" ] || {
  echo "usage: package-desktop.sh --type T --version X.Y.Z --out DIR [--commit SHA] (jar/icon come from bazel run)" >&2
  exit 2
}
# The Bazel graph only has the Linux Skia natives and a PNG icon, so other targets would package a broken app.
case "$type" in app-image|deb|rpm) ;; *) echo "unsupported --type: $type (app-image, deb or rpm)" >&2; exit 2 ;; esac
[ "$(uname -s)" = Linux ] || { echo "package-desktop.sh only packages on Linux" >&2; exit 2; }
case "$out" in /*) ;; *) echo "--out must be absolute (bazel run changes directory)" >&2; exit 2 ;; esac

version=${version#v}
# jpackage needs MAJOR > 0: 0.x.y ships as 1.x.y package metadata; app.version keeps the public version.
pkg_version=$version
[ "${version%%.*}" != "0" ] || pkg_version="1.${version#*.}"
pkg_version=${pkg_version%%-*}

jpackage=${JAVA_HOME:+$JAVA_HOME/bin/}jpackage
jdeps=${JAVA_HOME:+$JAVA_HOME/bin/}jdeps

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/input" "$out"
cp "$jar" "$work/input/stelekit.jar"

# Runtime image modules: what the fat jar needs (jdeps warns about split packages on stdout, so keep only the
# last line and drop JDK-internal modules jlink cannot resolve), plus the ones found only by reflection/ServiceLoader.
detected=$("$jdeps" --multi-release 21 --ignore-missing-deps --print-module-deps "$work/input/stelekit.jar" 2>"$work/jdeps.err" | tail -1) \
  || { cat "$work/jdeps.err" >&2; echo "jdeps failed (needs a JDK 21+)" >&2; exit 1; }
mods=$(printf '%s' "$detected" | tr ',' '\n' | grep -v '^jdk\.internal\.' | paste -sd, -)
[ -n "$mods" ] || { echo "jdeps found no modules" >&2; exit 1; }
mods="$mods,java.sql,java.logging,java.management,java.net.http,java.xml,jdk.unsupported,jdk.crypto.ec,jdk.zipfs"

args=(
  --type "$type" --name stelekit --app-version "$pkg_version"
  --input "$work/input" --main-jar stelekit.jar --main-class dev.stapler.stelekit.desktop.MainKt
  --dest "$out" --icon "$icon" --add-modules "$mods"
  --java-options "-Dapp.version=$version"
  --java-options "-Dapp.gitCommit=$commit"
  --java-options "--add-opens=java.base/java.lang=ALL-UNNAMED"
  --java-options "-Dfile.encoding=UTF-8"
  --java-options "-Dcompose.application.configure.swing.globals=true"  # as the Gradle launcher does
)
case "$type" in
  deb|rpm) args+=(--linux-app-category office --description "Markdown-based outliner and note-taking app") ;;
esac
# jpackage derives deb Depends from the unpacked image; Skia's native library stays inside the jar.
[ "$type" != deb ] || args+=(--linux-package-deps "libgl1, libfontconfig1, libstdc++6")

"$jpackage" "${args[@]}"
