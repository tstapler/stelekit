#!/usr/bin/env bash
# Fails when a lock in third_party/kmp_klibs (wasmJs, iOS) does not match its .deps.json, or when
# wasmjs.deps.json drifts from MODULE.bazel. `--write` regenerates them. Needs python3 and network.
set -euo pipefail
cd "$(dirname "$0")/../.."
[ $# -gt 0 ] || set -- --check
exec python3 -I third_party/kmp_klibs/resolve_lock.py "$@"
