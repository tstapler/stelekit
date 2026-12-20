#!/usr/bin/env bash
# Parses the js("...") snippets Kotlin/Wasm generates (stelekit-kmp.import-object.mjs) with node, so a snippet that
# is not a valid JavaScript expression (for example `js("if (x) y()")`, which becomes `(x) => if (x) y()`) fails here
# without waiting for the bundling step (CI catches it there: `bazel build //kmp:web_app`).
# Wrap statements in braces or write one expression. Usage: scripts/wasm-import-object-check.sh
set -euo pipefail
cd "$(dirname "$0")/.."
bazel build //kmp:web_wasm_unoptimized
file=bazel-bin/kmp/web_wasm_unoptimized/stelekit-kmp.import-object.mjs
node --check "$file"
echo "ok: $file"
