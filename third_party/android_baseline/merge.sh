#!/bin/bash
# rules_android's profile merge tool: `--input a --input b --output out` concatenates.
set -euo pipefail
inputs=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --input) inputs+=("$2") ;;
    --output) out="$2" ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
  shift 2
done
# A file without a final newline would otherwise glue its last rule to the next file's first line.
for f in "${inputs[@]}"; do cat "$f"; echo; done > "$out"
