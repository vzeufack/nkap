#!/bin/bash
set -euo pipefail
export PATH="/usr/bin:/bin:$PATH"

# Run from this script's folder (oltp/), where docker-compose.yml and .env live
cd "$(dirname "$0")"

set -a
source ./.env
set +a

mkdir -p ~/nkap-backups
stamp=$(date +%F_%H%M)
docker compose exec -T db pg_dump -U $POSTGRES_USER -d $POSTGRES_DB | gzip > ~/nkap-backups/nkap_$stamp.sql.gz

# Warehouse (bronze change history), only once the OLAP stack is set up.
# A failure here must not stop the app backup from going offsite, so report it at the end.
olap_failed=0
if [ -f ../olap/.env ]; then
    olap_file=~/nkap-backups/nkap_dwh_$stamp.sql.gz
    if ! docker compose -f ../olap/docker-compose.olap.yml --env-file ../olap/.env exec -T olap-db \
            sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB"' | gzip > "$olap_file"; then
        rm -f "$olap_file"
        echo "$(date) OLAP backup failed" >&2
        olap_failed=1
    fi
fi

find ~/nkap-backups/ -name '*.sql.gz' -mtime +31 -delete
rclone delete OneDrive:nkap-backups/ --min-age 31d
rclone copy ~/nkap-backups/ OneDrive:nkap-backups/ --min-age 1m

exit $olap_failed
