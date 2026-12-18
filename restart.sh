#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

# Restarts the Mealie recipe helper (launchd daemon com.lantz.mealie-helper) and waits for its
# health endpoint.
exec "$(dirname "$0")/../cluster-build/ops/restart-service.sh" com.lantz.mealie-helper \
  http://localhost:8084/actuator/health 'mealie-helper-.*\.jar'
