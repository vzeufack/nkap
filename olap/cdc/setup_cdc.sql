-- CDC setup on the OLTP database. Safe to re-run, e.g. after restoring a backup:
-- it all applies in one transaction, or not at all.
-- Run as the user that owns the tables (in the official image, POSTGRES_USER):
--   docker compose exec -T db psql -U <owner> -d <database> -v dbz_pw='<password>' < setup_cdc.sql
-- The password must match oltp_password in olap/connect/secrets.properties.
-- A re-run resets the role's password to the one you pass.

\set ON_ERROR_STOP on

BEGIN;

-- 1. Role Debezium connects as: replication rights, read-only on the captured tables
--    (roles outlive the database, so it may already exist)
SELECT 'CREATE ROLE debezium'
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'debezium') \gexec
ALTER ROLE debezium WITH LOGIN REPLICATION PASSWORD :'dbz_pw';
GRANT CONNECT ON DATABASE :"DBNAME" TO debezium;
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
SELECT 'CREATE PUBLICATION nkap_dbz_pub'
WHERE NOT EXISTS (SELECT FROM pg_publication WHERE pubname = 'nkap_dbz_pub') \gexec
ALTER PUBLICATION nkap_dbz_pub SET TABLE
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

COMMIT;

-- 4. Checks
SHOW wal_level;  -- must be 'logical'
SELECT pubname, schemaname, tablename FROM pg_publication_tables WHERE pubname = 'nkap_dbz_pub';
SELECT relname, relreplident FROM pg_class
WHERE relname IN ('app_user','accounts','budget','budget_group','budget_group_mapping',
                  'category','budget_category','transactions');  -- relreplident = 'f'
