#!/usr/bin/env bash
# Build the macOS dmg or Windows msi release asset with Bazel + jpackage (whichever matches this OS).
# Used by release.yml and bazel-ci.yml, so a pull request exercises the same steps as a release.
# usage: package-desktop-release.sh <version> <outdir>
set -euo pipefail

version=${1:?version}
mkdir -p "${2:?output directory}"
out=$(cd "$2" && pwd)  # also turns a Windows path into the /d/... form package-desktop.sh needs
cd "$(dirname "$0")/../.."
commit=$(git rev-parse --short=8 HEAD)
jar=//kmp/src/jvmMain/kotlin:desktop_app_fat_deploy.jar

case "$(uname -s)" in
  Darwin)
    bazel build "$jar" //kmp/src/jvmMain/resources/icons:icon_icns
    type=dmg suffix=macos.dmg
    icons=(--icon unused --icon-icns "$PWD/bazel-bin/kmp/src/jvmMain/resources/icons/icon.icns")
    ;;
  MINGW*|MSYS*)
    # The Android profgen repository rule shells out to `unzip`; not every runner image's Git ships it.
    command -v unzip || choco install unzip --version=6.0.0.20250209 -y --no-progress
    command -v unzip
    # Short output root because of the Windows path length limit.
    bazel --output_user_root=C:/b build --verbose_failures --action_env=PATH --host_action_env=PATH "$jar"
    type=msi suffix=windows.msi
    icons=(--icon unused --icon-ico "$PWD/kmp/src/jvmMain/resources/icons/icon.ico")
    ;;
  *) echo "unsupported OS (Linux uses package-linux-release.sh): $(uname -s)" >&2; exit 2 ;;
esac

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
kmp/package-desktop.sh --type "$type" --version "$version" --commit "$commit" --out "$work" \
  --jar "$PWD/bazel-bin/kmp/src/jvmMain/kotlin/desktop_app_fat_deploy.jar" "${icons[@]}"
mv "$work"/*."$type" "$out/SteleKit-${version}-${suffix}"
ls -l "$out"
