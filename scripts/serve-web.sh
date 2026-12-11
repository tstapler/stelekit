#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

echo "Building wasmJs distribution..."
bazel build //kmp:web_app

DIST=$(mktemp -d)
tar -xzf bazel-bin/kmp/web_dist.tar.gz -C "$DIST"
echo ""
echo "Starting local server at http://localhost:8765"
echo "Serving: $DIST"
PORT=8765 DEMO_DIST="$DIST" node e2e/server.mjs
