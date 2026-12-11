# CDC runbook

How to set up, check, restore and reset the pipeline that copies changes from the app's database (OLTP) into the warehouse (OLAP):

`OLTP Postgres → Debezium source → Kafka → JDBC sink → bronze_* tables`

`<repo>` is the folder this repository is cloned into.

## Moving an existing deployment to the `oltp/` layout

Only for a machine that still runs the app from the repository root.

```bash
cd <repo>
docker compose down                          # no -v: that would delete the database
git pull
mv .env oltp/.env
cd oltp
docker compose config | grep -A2 '^volumes'  # must say nkap_pgdata
docker compose up -d --build
docker volume ls                             # there must be no new oltp_pgdata
```

Then point the backup cron job at `<repo>/oltp/backup.sh` and run the script once by hand.

## First-time setup

### 1. Start the app stack

```bash
cd <repo>/oltp
cp .env.example .env                         # new machine only; fill in the passwords
docker compose up -d --build
docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SHOW wal_level;"'   # logical
```

The app must have started once, because Flyway creates the tables the next step needs.

### 2. Create the CDC role and publication

```bash
cd <repo>/oltp
set -a; source .env; set +a
docker compose exec -T db psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  -v dbz_pw="$DEBEZIUM_PASSWORD" < ../olap/cdc/setup_cdc.sql
```

The script is safe to re-run.

### 3. Start the OLAP stack

```bash
cd <repo>/olap
cp .env.example .env
cp connect/secrets.properties.example connect/secrets.properties
```

Fill in both files. Two pairs of passwords must match:

| Value | Must equal |
|---|---|
| `oltp_password` in `secrets.properties` | `DEBEZIUM_PASSWORD` in `oltp/.env` |
| `olap_password` in `secrets.properties` | `OLAP_SINK_PASSWORD` in `olap/.env` |

```bash
docker compose -f docker-compose.olap.yml --env-file .env up -d
docker compose -f docker-compose.olap.yml ps    # all three healthy
```

### 4. Register the connectors

```bash
./scripts/register-connectors.sh
```

It ends with a health check and fails if anything is not running.

## Checking the pipeline

```bash
<repo>/olap/scripts/check-pipeline.sh
```

It checks both connectors and the replication slot, and exits 1 if anything is wrong. To run it every 15 minutes and keep only the failures, add this to the crontab:

```cron
*/15 * * * * out=$(<repo>/olap/scripts/check-pipeline.sh 2>&1) || echo "$(date) $out" >> $HOME/nkap-cdc-alerts.log
```

Two limits make a long outage expensive:

- **Source down:** once the slot holds back more than 2GB of WAL, Postgres invalidates it and you need a [full reset](#full-reset).
- **Sink down:** Kafka keeps events for 7 days. Anything older that the sink hasn't read is lost.

## Adding a column to a captured table

The sink stops if an event has a column bronze doesn't. Add the column to the bronze table **before** deploying the Flyway migration, and add it to `olap/olap-db/init/01_bronze_ddl.sql` for new installs. If bronze shouldn't have it, add it to `column.exclude.list` in `nkap-source.json` and re-register first.

## Full reset

Use this when the slot was invalidated or the OLTP database was replaced. It **deletes all bronze history** and starts again from a snapshot of the current data.

```bash
# 1. Wipe Kafka, the connectors and the warehouse
cd <repo>/olap
docker compose -f docker-compose.olap.yml --env-file .env down -v

# 2. Drop the old slot
cd <repo>/oltp
docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT pg_drop_replication_slot(slot_name) FROM pg_replication_slots WHERE slot_name = '"'nkap_dbz_slot'"';"'
```

Then do steps 2 to 4 of [First-time setup](#first-time-setup), keeping your existing `.env` and `secrets.properties`.

## Restoring a backup on a test machine

This puts real financial data on that machine. Keep its disk encrypted and delete the downloaded file afterwards.

1. Copy the backup over: `scp <server>:~/nkap-backups/<file>.sql.gz ~/Downloads/`
2. Do steps 1 and 2 of [Full reset](#full-reset). Postgres won't drop a database that still has a replication slot.
3. Recreate the database and load the backup:

   ```bash
   cd <repo>/oltp
   docker compose stop app
   docker compose exec db sh -c 'dropdb -U "$POSTGRES_USER" "$POSTGRES_DB" && createdb -U "$POSTGRES_USER" "$POSTGRES_DB"'
   gunzip -c ~/Downloads/<file>.sql.gz | \
     docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1'
   docker compose start app
   ```

4. Log in with the **server's** credentials, then do steps 2 to 4 of [First-time setup](#first-time-setup), keeping your existing `.env` and `secrets.properties`.

If the load fails with `role "..." does not exist`, the backup refers to a role this machine lacks:

- **`debezium`:** the backup was taken after CDC was set up. Create the role, then repeat step 3. `setup_cdc.sql` sets its password later.

  ```bash
  docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "CREATE ROLE debezium;"'
  ```

- **The server's database owner:** use the same `POSTGRES_USER` as the server, or add `sed '/OWNER TO/d' |` after `gunzip`.

## Versions

Set in `olap/.env`. These are the versions the pipeline has been run with:

| Component | Version |
|---|---|
| Postgres (both databases) | 18 |
| Kafka | 3.9.1 |
| Debezium Connect | 3.5 (3.5.2.Final) |
