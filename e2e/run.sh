#!/usr/bin/env bash
# Starts the packaged jar on a disposable database and runs the browser test. Needs PostgreSQL and a built jar.
set -euo pipefail
cd "$(dirname "$0")/.."
export SKILLTREE_MASTER_KEY=$(openssl rand -base64 32)
export SKILLTREE_ADMIN_USERNAME=admin SKILLTREE_ADMIN_PASSWORD=e2e-only-password
java -jar target/skilltree-*.jar > target/e2e-app.log 2>&1 &
app=$!
trap 'kill $app' EXIT
for _ in $(seq 60); do curl -sf localhost:8080/actuator/health > /dev/null && break; sleep 1; done
E2E_PASSWORD=$SKILLTREE_ADMIN_PASSWORD node e2e/smoke.js
