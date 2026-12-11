-- Nkap OLAP: bronze layer DDL (append-only CDC landing tables, Debezium JDBC sink)
-- One row per change event. No PKs, FKs, CHECKs, UNIQUEs, NOT NULLs, identities or sequences.
--   cdc_ts          commit time on the source (Debezium source.ts_ms), UTC
--   operation_type  r = snapshot, c = insert, u = update, d = delete
--   cdc_lsn         source WAL position; tie-breaker when two changes share a cdc_ts
--                   (not in the ER diagram; drop it here and in the source connector if unwanted)
-- Delete rows ('d') carry only the key columns unless the source table uses REPLICA IDENTITY FULL.
-- Excluded at the source connector: app_user.password, accounts.financial_institution_id

CREATE TABLE public.bronze_app_user (
    cdc_ts          timestamptz,
    operation_type  varchar(1),
    cdc_lsn         bigint,
    id              bigint,
    email           varchar(255)
);

CREATE TABLE public.bronze_accounts (
    cdc_ts          timestamptz,
    operation_type  varchar(1),
    cdc_lsn         bigint,
    id              bigint,
    account_type    varchar(255),
    name            varchar(255),
    balance         numeric(38,2),
    app_user_id     bigint
);

CREATE TABLE public.bronze_budget (
    cdc_ts          timestamptz,
    operation_type  varchar(1),
    cdc_lsn         bigint,
    id              bigint,
    budget_month    varchar(255),
    budget_year     integer,
    app_user_id     bigint
);

CREATE TABLE public.bronze_budget_group (
    cdc_ts          timestamptz,
    operation_type  varchar(1),
    cdc_lsn         bigint,
    id              bigint,
    name            varchar(255),
    is_default      boolean
);

CREATE TABLE public.bronze_budget_group_mapping (
    cdc_ts          timestamptz,
    operation_type  varchar(1),
    cdc_lsn         bigint,
    budget_id       bigint,
    group_id        bigint
);

CREATE TABLE public.bronze_category (
    cdc_ts          timestamptz,
    operation_type  varchar(1),
    cdc_lsn         bigint,
    id              bigint,
    name            varchar(100),
    balance         numeric(19,2),
    group_id        bigint
);

CREATE TABLE public.bronze_budget_category (
    cdc_ts          timestamptz,
    operation_type  varchar(1),
    cdc_lsn         bigint,
    id              bigint,
    budget_id       bigint,
    category_id     bigint,
    allocation      numeric(19,2)
);

CREATE TABLE public.bronze_transactions (
    cdc_ts              timestamptz,
    operation_type      varchar(1),
    cdc_lsn             bigint,
    id                  bigint,
    amount              numeric(19,2),
    transaction_date    date,
    direction           varchar(255),
    transaction_type    varchar(255),
    description         varchar(100),
    note                varchar(500),
    transfer_id         uuid,
    budget_id           bigint,
    account_id          bigint,
    budget_category_id  bigint
);
