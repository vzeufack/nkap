#!/usr/bin/env bash
# Read-only health check: connector and task states, and the replication slot on the OLTP database.
# Prints one line per check and exits 1 if any fails, so cron or a monitor can alert on it.
# Usage (from anywhere):  <repo>/olap/scripts/check-pipeline.sh
set -uo pipefail

CONNECT_URL="${CONNECT_URL:-http://localhost:8083}"
# Alert well before max_slot_wal_keep_size (2GB), where Postgres invalidates the slot
MAX_SLOT_LAG_MB="${MAX_SLOT_LAG_MB:-512}"
OLTP_COMPOSE="$(cd "$(dirname "$0")/../.." && pwd)/oltp/docker-compose.yml"
failed=0

ok()   { echo "OK    $1"; }
fail() { echo "FAIL  $1"; failed=1; }

check_connector() {
  local name="$1" json states
  if ! json="$(curl -fsS --max-time 10 "$CONNECT_URL/connectors/$name/status")"; then
    fail "$name: no status from $CONNECT_URL"
    return
  fi
  # First state is the connector's, the rest are its tasks'
  states="$(grep -oE '"state":"[A-Z_]+"' <<< "$json" | cut -d'"' -f4 | paste -sd' ')"
  if [[ "$states" == "RUNNING RUNNING" ]]; then
    ok "$name: connector and task running"
  else
    fail "$name: states are '${states}', expected 'RUNNING RUNNING' (connector, task)"
    echo "      After fixing the cause, restart it with:"
    echo "      curl -X POST '$CONNECT_URL/connectors/$name/restart?includeTasks=true&onlyFailed=true'"
  fi
}

check_slot() {
  local row active wal_status lag_mb
  if ! row="$(docker compose -f "$OLTP_COMPOSE" exec -T db sh -c \
      'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -AtF " "' <<'SQL'
SELECT active, wal_status,
       coalesce((pg_wal_lsn_diff(pg_current_wal_lsn(), restart_lsn) / 1048576)::bigint, -1)
FROM pg_replication_slots WHERE slot_name = 'nkap_dbz_slot';
SQL
  )"; then
    fail "replication slot: could not query the OLTP database"
    return
  fi
  read -r active wal_status lag_mb <<< "$row"
  if [[ -z "$row" ]]; then
    fail "replication slot: nkap_dbz_slot does not exist"
  elif [[ "$wal_status" == "lost" ]]; then
    fail "replication slot: invalidated; see docs/cdc-runbook.md \"Full reset\""
  elif [[ "$active" != "t" ]]; then
    fail "replication slot: not in use, holding back ${lag_mb}MB of WAL"
  elif (( lag_mb > MAX_SLOT_LAG_MB )); then
    fail "replication slot: holding back ${lag_mb}MB of WAL (limit ${MAX_SLOT_LAG_MB}MB)"
  else
    ok "replication slot: active, holding back ${lag_mb}MB of WAL"
  fi
}

check_connector nkap-source
check_connector nkap-bronze-sink
check_slot
exit "$failed"
