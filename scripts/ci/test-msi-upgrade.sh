#!/usr/bin/env bash
# Windows: install a released msi, install a newer candidate over it, and require that the candidate replaced it
# (one registered product, no files left from the old one, app launches).
# usage: test-msi-upgrade.sh <released.msi> <candidate.msi> <candidate X.Y.Z>
set -euo pipefail
trap 'echo "::error::test-msi-upgrade.sh failed at line $LINENO"' ERR

old=$(realpath "${1:?released msi}")
new=$(realpath "${2:?candidate msi}")
version=${3:?candidate version}
version=${version#v}
cd "$(dirname "$0")/../.."
install_dir="/c/Program Files/stelekit"

products() { # "<product code> <version>" per installed SteleKit
  # shellcheck disable=SC2016  # PowerShell variables
  powershell -NoProfile -Command '
    $roots = "HKLM:\Software", "HKLM:\Software\WOW6432Node", "HKCU:\Software"
    Get-ItemProperty ($roots | ForEach-Object { "$_\Microsoft\Windows\CurrentVersion\Uninstall\*" }) -ErrorAction SilentlyContinue |
      Where-Object { $_.DisplayName -eq "stelekit" } | ForEach-Object { "$($_.PSChildName) $($_.DisplayVersion)" }
    exit 0  # a missing registry key (suppressed above) would otherwise make powershell exit 1
  ' | tr -d '\r'
}
msi() { # <msiexec action> <msi path or product code>
  local log; log=$(mktemp)
  MSYS_NO_PATHCONV=1 msiexec "$1" "$2" /qn /norestart '/l*v' "$(cygpath -w "$log")" \
    || { tr -d '\0' < "$log" | tail -n 40; echo "::error::msiexec $1 $2 failed"; exit 1; }
}
one_product() { # <label>
  installed=$(products)
  echo "installed after $1: ${installed:-none}"
  [ "$(grep -c . <<<"$installed")" = 1 ] || { echo "::error::expected exactly one SteleKit product after $1"; exit 1; }
}

# Start clean: an earlier step may have left the candidate installed.
for code in $(products | cut -d' ' -f1); do msi /x "$code"; done
[ -z "$(products)" ] || { echo "::error::could not uninstall: $(products)"; exit 1; }

msi /i "$(cygpath -w "$old")"
one_product "installing the release"
before=$installed

scripts/ci/smoke-desktop-installer.sh "$new"  # installs over the release, then launches the app
one_product "upgrading to the candidate"
[ "$installed" != "$before" ] || { echo "::error::the release is still the installed product"; exit 1; }
# jpackage metadata maps 0.x.y to 1.x.y (kmp/package-desktop.sh).
expected=$version
[ "${version%%.*}" != 0 ] || expected="1.${version#*.}"
[ "${installed#* }" = "$expected" ] || { echo "::error::installed version is ${installed#* }, expected $expected"; exit 1; }
jars=$(cd "$install_dir/app" && ls -- *.jar)
[ "$jars" = stelekit.jar ] || { echo "::error::files left over from the old install: $jars"; exit 1; }
grep -q -- "-Dapp.version=$version" "$install_dir/app/stelekit.cfg"
echo "upgrade test passed: $before -> $installed"
