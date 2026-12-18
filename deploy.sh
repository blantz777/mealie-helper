#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

# Checks and builds the Mealie recipe helper (Java + frontend), copies run.sh to
# ~/ai-env/mealie-helper; cluster-build/ops/activate.sh puts the jar there (keeping the previous releases),
# restarts it and smoke-tests it (a failure rolls back). SKIP_CHECKS=1 skips the checks. Any failed step
# stops the script.
set -euo pipefail

# --rollback: the previous release, restarted and smoke-tested; --list: the releases kept.
case "${1:-}" in --rollback | --list) exec "$(dirname "$0")/../cluster-build/ops/activate.sh" mealie-helper "$1" ;; esac
GIT="$(cd "$(dirname "$0")/.." && pwd)"
APP_HOME="$HOME/ai-env/mealie-helper"

cd "$GIT/cluster-build"
[[ "${SKIP_CHECKS:-0}" == 1 ]] || ./check-all.sh mealie-helper
./gradlew :mealie-helper:clean :mealie-helper:bootJar
mkdir -p "$APP_HOME"
cp "$GIT/mealie-helper/run.sh" "$APP_HOME/"
"$GIT/cluster-build/ops/activate.sh" mealie-helper "$GIT"/mealie-helper/build/libs/mealie-helper-*.jar
