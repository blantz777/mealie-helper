#!/bin/bash
# Restarts the Mealie recipe helper (launchd daemon com.lantz.mealie-helper) and waits for its
# health endpoint.
exec "$(dirname "$0")/../cluster-build/ops/restart-service.sh" com.lantz.mealie-helper \
  http://localhost:8084/actuator/health 'mealie-helper-.*\.jar'
