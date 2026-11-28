#!/usr/bin/env bash
# Values for stamped Bazel actions (--workspace_status_command).
echo "STABLE_GIT_COMMIT $(git rev-parse --short=8 HEAD 2>/dev/null || echo unknown)"
