#!/bin/bash
set -euo pipefail
export PATH="/usr/bin:/bin:$PATH"

# Run from this script's folder (oltp/), where docker-compose.yml and .env live
cd "$(dirname "$0")"

set -a
source ./.env
set +a

mkdir -p ~/nkap-backups
docker compose exec -T db pg_dump -U $POSTGRES_USER -d $POSTGRES_DB | gzip > ~/nkap-backups/nkap_$(date +%F_%H%M).sql.gz
find ~/nkap-backups/ -name '*.sql.gz' -mtime +31 -delete
rclone delete OneDrive:nkap-backups/ --min-age 31d
rclone copy ~/nkap-backups/ OneDrive:nkap-backups/ --min-age 1m