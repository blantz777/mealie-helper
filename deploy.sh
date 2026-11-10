#!/bin/bash
# Checks and builds the Mealie recipe helper (Java + frontend), copies the jar and run.sh to
# ~/ai-env/mealie-helper, and restarts it through launchd. SKIP_CHECKS=1 skips the checks. Any failed step
# stops the script.
set -euo pipefail
GIT="$(cd "$(dirname "$0")/.." && pwd)"
APP_HOME="$HOME/ai-env/mealie-helper"

cd "$GIT/cluster-build"
[[ "${SKIP_CHECKS:-0}" == 1 ]] || ./check-all.sh mealie-helper
./gradlew :mealie-helper:clean :mealie-helper:bootJar
mkdir -p "$APP_HOME"
cp "$GIT"/mealie-helper/build/libs/mealie-helper-*.jar "$GIT/mealie-helper/run.sh" "$APP_HOME/"
"$GIT/mealie-helper/restart.sh"
