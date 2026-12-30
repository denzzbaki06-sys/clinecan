#!/usr/bin/env bash
# Disposable CI instance only. Never target an operator's project or database.
set -euo pipefail
: "${RUNNER_TEMP:?Needs a disposable CI runner}"
export STAGE_SECRETS="$RUNNER_TEMP/cc-stage-$RANDOM"
export COMPOSE_PROJECT_NAME="cc-ci-$RANDOM"
bash staging/iyzico-check.sh
dc=(docker compose -f staging/compose.yaml)
staging/pilot.sh init 5
trap '"${dc[@]}" down -v' EXIT
"${dc[@]}" up --build -d
for attempt in {1..45}; do
  if staging/ops.sh check 2>/dev/null; then break; fi
  sleep 2
done
staging/ops.sh check
PILOT_TEST=1 python3 staging/probe.py
snapshot=$(staging/ops.sh backup)
staging/ops.sh restore-test "$snapshot"
echo 'TLS authentication, invitation, simulator policy and restore drill passed'
