#!/usr/bin/env bash
set -euo pipefail
exec "${BUILD_WORKSPACE_DIRECTORY:-.}/scripts/screenshots.sh" record android "$@"
