#!/usr/bin/env bash
# Fails when third_party/kmp_klibs/wasmjs.lock.json does not match wasmjs.deps.json, or when that
# file's versions drift from MODULE.bazel. `--write` regenerates the lock. Needs python3 and network.
set -euo pipefail
cd "$(dirname "$0")/../.."
[ $# -gt 0 ] || set -- --check
exec python3 -I third_party/kmp_klibs/resolve_lock.py "$@"
