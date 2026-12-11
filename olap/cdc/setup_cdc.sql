-- One-time CDC setup on the OLTP database (nkapdb).
-- Run as the user that owns the tables (in the official image, POSTGRES_USER):
--   docker compose exec -T db psql -U <owner> -d nkapdb -v dbz_pw='<password>' < setup_cdc.sql
-- The password must match oltp_password in olap/connect/secrets.properties.

\set ON_ERROR_STOP on

-- 1. Role Debezium connects as: replication rights, read-only on the captured tables
CREATE ROLE debezium WITH LOGIN REPLICATION PASSWORD :'dbz_pw';
GRANT CONNECT ON DATABASE nkapdb TO debezium;
GRANT USAGE ON SCHEMA public TO debezium;
GRANT SELECT ON
    public.app_user,
    public.accounts,
    public.budget,
    public.budget_group,
    public.budget_group_mapping,
    public.category,
    public.budget_category,
    public.transactions
TO debezium;

-- 2. Publication: the list of tables whose changes Postgres sends to Debezium.
--    Created here, by the table owner, so Debezium doesn't need ownership rights
--    (the connector uses publication.autocreate.mode=disabled).
CREATE PUBLICATION nkap_dbz_pub FOR TABLE
    public.app_user,
    public.accounts,
    public.budget,
    public.budget_group,
    public.budget_group_mapping,
    public.category,
    public.budget_category,
    public.transactions;

-- 3. Full rows on UPDATE/DELETE, so delete events in bronze carry every column,
--    not just the primary key. Costs some extra WAL, which is negligible at Nkap's volume.
ALTER TABLE public.app_user             REPLICA IDENTITY FULL;
ALTER TABLE public.accounts             REPLICA IDENTITY FULL;
ALTER TABLE public.budget               REPLICA IDENTITY FULL;
ALTER TABLE public.budget_group         REPLICA IDENTITY FULL;
ALTER TABLE public.budget_group_mapping REPLICA IDENTITY FULL;
ALTER TABLE public.category             REPLICA IDENTITY FULL;
ALTER TABLE public.budget_category      REPLICA IDENTITY FULL;
ALTER TABLE public.transactions         REPLICA IDENTITY FULL;

-- 4. Checks
SHOW wal_level;  -- must be 'logical'
SELECT pubname, schemaname, tablename FROM pg_publication_tables WHERE pubname = 'nkap_dbz_pub';
SELECT relname, relreplident FROM pg_class
WHERE relname IN ('app_user','accounts','budget','budget_group','budget_group_mapping',
                  'category','budget_category','transactions');  -- relreplident = 'f'
