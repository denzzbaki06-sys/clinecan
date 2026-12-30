#!/usr/bin/env bash
# Offline only: inspect rendered wiring without creating containers or reading keys.
set -euo pipefail
cd "$(dirname "$0")"
export STAGE_SECRETS=/nonexistent/phase61 IYZICO_STAGE_HOST=payments.example.invalid
dc=(docker compose --env-file /dev/null -f compose.yaml -f iyzico-sandbox.yaml config)
if IYZICO_STAGE_HOST='' "${dc[@]}" -q 2>/dev/null; then exit 1; fi
"${dc[@]}" --format json | python3 -c '
import json, sys
config = json.load(sys.stdin)
api = config["services"]["api"]
env = api["environment"]
assert env["SAAS_AI_MODE"] == "simulation" and env["SAAS_EDITS_ALLOW_PROVIDER"] == "false"
assert env["SAAS_PAYMENTS_MODE"] == "iyzico-sandbox"
assert env["SAAS_PAYMENTS_CALLBACK"] == "https://payments.example.invalid/api/saas/payments/callback"
assert {s["target"] for s in api["secrets"]} == {
    "spring.datasource.password", "saas.payments.api-key", "saas.payments.secret"}
assert not api.get("ports")
assert all(p["host_ip"] == "127.0.0.1" for p in config["services"]["gateway"]["ports"])
print("Offline sandbox wiring OK")
'
