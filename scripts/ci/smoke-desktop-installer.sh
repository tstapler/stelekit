#!/usr/bin/env bash
# Mount a dmg or install an msi, then run smoke-desktop-app.sh against the app inside.
# usage: smoke-desktop-installer.sh <installer.dmg|installer.msi>
set -euo pipefail

installer=$(realpath "${1:?installer}")
cd "$(dirname "$0")/../.."

case "$installer" in
  *.dmg)
    mnt=$(mktemp -d)
    hdiutil attach "$installer" -mountpoint "$mnt" -nobrowse -quiet
    # Callers attach this image again, so it must really be unmounted.
    detach() { for _ in 1 2 3 4 5; do hdiutil detach "$mnt" -quiet && return; sleep 3; done; hdiutil detach "$mnt" -force; }
    trap detach EXIT
    app="$mnt/stelekit.app"
    codesign --verify --deep --verbose=2 "$app"
    signature=$(codesign --display --verbose=2 "$app" 2>&1)
    grep -q '^Signature=adhoc' <<<"$signature" || { echo "::error::app is not ad-hoc signed: $signature"; exit 1; }
    test "$(plutil -extract NSSupportsAutomaticGraphicsSwitching raw "$app/Contents/Info.plist")" = true
    scripts/ci/smoke-desktop-app.sh "$app/Contents/MacOS/stelekit"
    ;;
  *.msi)
    log=$(mktemp)
    MSYS_NO_PATHCONV=1 msiexec /i "$(cygpath -w "$installer")" /qn '/l*v' "$(cygpath -w "$log")" \
      || { tr -d '\0' < "$log" | tail -n 40; echo "::error::msi install failed"; exit 1; }
    scripts/ci/smoke-desktop-app.sh "/c/Program Files/stelekit/stelekit.exe"
    ;;
  *) echo "unsupported installer: $installer" >&2; exit 2 ;;
esac
