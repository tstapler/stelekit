#!/usr/bin/env bash
# Smoke-test a packaged desktop launcher: the headless sketch CLI (bundled docs, then a Skia render), the browser
# extension's host (Linux and macOS), then a window that stays up without logging a class-loading or native-library failure.
# usage: smoke-desktop-app.sh <launcher>    Linux (needs xvfb-run), macOS, or Windows (Git bash)
set -euo pipefail

app=$(realpath "${1:?launcher}")
cd "$(dirname "$0")/../.."
export APPIMAGE_EXTRACT_AND_RUN=1 # AppImages cannot FUSE-mount on CI runners
os=$(uname -s)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

limit() { # macOS has no `timeout`
  if command -v timeout > /dev/null; then timeout 120 "$@"; else perl -e 'alarm 120; exec @ARGV' "$@"; fi
}
for doc in skill format schema grid-script; do
  limit "$app" sketch "$doc" > "$work/doc.txt"
  test -s "$work/doc.txt" || { echo "::error::sketch $doc printed nothing"; exit 1; }
done
limit "$app" sketch build docs/reference/sketch-examples/room.spec.json \
  --out "$work/s.v2.json" --render "$work/s.png"
test -s "$work/s.png"
echo "sketch render ok: $(wc -c < "$work/s.png") bytes"

# The browser extension's way in: register with a made-up browser, then start what was registered as Chrome does.
if [ "$os" != Linux ] && [ "$os" != Darwin ]; then
  echo "no browser extension on $os"
else
  python3 - "$app" "$work/home" <<'PY'
import json, os, pathlib, struct, subprocess, sys, time

app, home = sys.argv[1], pathlib.Path(sys.argv[2])
mac = sys.platform == "darwin"
browser = home / ("Library/Application Support/Google/Chrome" if mac else ".config/google-chrome")
browser.mkdir(parents=True)
# JAVA_TOOL_OPTIONS: Java takes the home folder from the account, not from HOME.
env = {k: v for k, v in os.environ.items() if k != "XDG_CONFIG_HOME"}
env |= {"HOME": str(home), "JAVA_TOOL_OPTIONS": f"-Duser.home={home}"}
subprocess.run([app, "browser-extension", "install"], env=env, check=True, timeout=120)
host = json.loads((browser / "NativeMessagingHosts/dev.stapler.stelekit.json").read_text())

# A browser doesn't pass this on, so what was registered has to manage without it.
env.pop("APPIMAGE_EXTRACT_AND_RUN", None)
clip = json.dumps({"protocol": 1, "kind": "page", "url": "https://example.com/", "title": "Smoke"}).encode()
start = time.monotonic()
run = subprocess.run([host["path"], host["allowed_origins"][0]], input=struct.pack("=I", len(clip)) + clip,
                     env=env, stdout=subprocess.PIPE, timeout=120)
took = time.monotonic() - start
reply = b'{"status":"queued","reason":"closed"}'
assert run.stdout == struct.pack("=I", len(reply)) + reply, f"browser host answered {run.stdout!r}"
waiting = list((home / ".stelekit/pending-captures").glob("*.json"))
assert len(waiting) == 1 and "[Smoke](https://example.com/)" in waiting[0].read_text(), waiting
print(f"browser extension ok: answered in {took:.1f}s")
PY
fi

log="$work/gui.log"
fail() { cat "$log"; echo "::error::$1"; exit 1; }
case "$os" in
  Linux)
    # shellcheck disable=SC2016  # the inner shell expands these
    xvfb-run --auto-servernum bash -c '
      # Its own process group: an AppImage runtime does not forward signals to the app it forks.
      setsid "$0" > "$1" 2>&1 & pid=$!
      sleep 30
      kill -0 "$pid" || exit 1
      kill -- "-$pid"; wait "$pid" || true' "$app" "$log" || fail "app exited within 30s"
    ;;
  *)
    "$app" > "$log" 2>&1 & pid=$!
    sleep 30
    kill -0 "$pid" 2> /dev/null || fail "app exited within 30s"
    case "$os" in
      # The jpackage launcher runs the JVM in a child process, so kill the tree.
      MINGW*|MSYS*) taskkill //F //T //PID "$(cat "/proc/$pid/winpid")" ;;
      *) kill "$pid" ;;
    esac
    wait "$pid" || true
    ;;
esac

# The startup line proves the output was captured, so an empty log cannot pass the grep below.
grep -q "Log file:" "$log" || fail "app output was not captured"
logs=("$log")
for f in "$HOME"/.stelekit/logs/*.log; do [ ! -f "$f" ] || logs+=("$f"); done
if grep -E "NoClassDefFoundError|ClassNotFoundException|NoSuchMethodError|ExceptionInInitializerError|UnsatisfiedLinkError|Exception in thread" "${logs[@]}"; then
  fail "app logged a startup failure"
fi
echo "smoke test passed: window up for 30s, ${#logs[@]} log(s) clean"
