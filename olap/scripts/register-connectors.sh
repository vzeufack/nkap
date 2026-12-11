#!/usr/bin/env bash
# Creates or updates both connectors. Safe to re-run: PUT /connectors/<name>/config is idempotent.
# Usage (from olap/):  ./scripts/register-connectors.sh
set -euo pipefail

CONNECT_URL="${CONNECT_URL:-http://localhost:8083}"
DIR="$(cd "$(dirname "$0")/../connectors" && pwd)"

put_config() {
  local name="$1"
  echo "==> Registering $name"
  curl -fsS -X PUT -H "Content-Type: application/json" \
       --data @"$DIR/$name.json" \
       "$CONNECT_URL/connectors/$name/config" > /dev/null
  echo "    ok"
}

status() {
  local name="$1"
  echo "==> $name status"
  curl -fsS "$CONNECT_URL/connectors/$name/status"
  echo
}

# Source first, so its topics exist before the sink subscribes to them
put_config nkap-source
echo "Waiting 30s for the initial snapshot to create topics..."
sleep 30
put_config nkap-bronze-sink
sleep 10

status nkap-source
status nkap-bronze-sink
