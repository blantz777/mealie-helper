#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

# Starts the Mealie recipe helper in the foreground (launchd supervises it:
# deploy/net.blantz.mealie-helper.plist). Runs the jar next to this script (deployed: ~/ai-env/mealie-helper)
# or build/libs (dev).
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$(ls -1 "$DIR"/mealie-helper-*.jar "$DIR"/build/libs/mealie-helper-*.jar 2>/dev/null | head -1 || true)"
[[ -n "$JAR" ]] || { echo "No mealie-helper jar next to $DIR or in build/libs" >&2; exit 1; }
mkdir -p "$DIR/logs"
[[ -e "$DIR/logs/mealie-helper.log" ]] && mv "$DIR/logs/mealie-helper.log" "$DIR/logs/mealie-helper.log.last"
exec java -jar "$JAR" "$@" >"$DIR/logs/mealie-helper.log" 2>&1 </dev/null
