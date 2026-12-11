#!/bin/bash
# Creates the role the JDBC sink connects as: insert and read only, no DDL.
# Runs once, on first start of the olap-db container (after 01_bronze_ddl.sql).
set -euo pipefail

psql -v ON_ERROR_STOP=1 \
     --username "$POSTGRES_USER" \
     --dbname "$POSTGRES_DB" \
     -v sink_pw="$OLAP_SINK_PASSWORD" <<-'EOSQL'
	CREATE ROLE cdc_sink LOGIN PASSWORD :'sink_pw';
EOSQL

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-EOSQL
	GRANT CONNECT ON DATABASE "$POSTGRES_DB" TO cdc_sink;
	GRANT USAGE ON SCHEMA public TO cdc_sink;
	GRANT SELECT, INSERT ON ALL TABLES IN SCHEMA public TO cdc_sink;
EOSQL
