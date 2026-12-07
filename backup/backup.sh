#!/bin/bash
# Backs up MoneyLog on a schedule: the database as a pg_dump archive, and keeps the backups of the
# last BACKUP_KEEP_DAYS days. Runs in the "backup" service of docker-compose.prod.yml.
#
#   BACKUP_INTERVAL_HOURS  hours between two backups (default 24)
#   BACKUP_KEEP_DAYS       days a backup is kept (default 14)
#   BACKUP_DIR             where backups are written
#
# The connection comes from the variables of config/postgres.env.
set -u

export PGHOST="${PGHOST:-postgres}"
export PGUSER="${POSTGRES_USER:?POSTGRES_USER is not set}"
export PGPASSWORD="${POSTGRES_PASSWORD:?POSTGRES_PASSWORD is not set}"
export PGDATABASE="${POSTGRES_DB:?POSTGRES_DB is not set}"

BACKUP_DIR="${BACKUP_DIR:-/backups}"
INTERVAL_HOURS="${BACKUP_INTERVAL_HOURS:-24}"
KEEP_DAYS="${BACKUP_KEEP_DAYS:-14}"

log() { echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) $*"; }

backup() {
  local stamp
  stamp="$(date -u +%Y%m%d-%H%M%S)"
  mkdir -p "$BACKUP_DIR"
  # Written under a temporary name and renamed when complete, so a backup that was cut short is
  # never mistaken for a whole one.
  if pg_dump --format=custom --no-owner --file="$BACKUP_DIR/.db-$stamp.tmp"; then
    mv "$BACKUP_DIR/.db-$stamp.tmp" "$BACKUP_DIR/moneylog-db-$stamp.dump"
    log "Database saved: moneylog-db-$stamp.dump"
  else
    rm -f "$BACKUP_DIR/.db-$stamp.tmp"
    log "ERROR: the database could not be saved"
    return 1
  fi
}

prune() {
  find "$BACKUP_DIR" -maxdepth 1 -type f \( -name 'moneylog-db-*.dump' -o -name '.*.tmp' \) \
    -mtime "+$KEEP_DAYS" -print -delete | while read -r file; do log "Removed old backup: $(basename "$file")"; done
}

# Without this the container would wait out its sleep before it stops.
trap 'exit 0' TERM INT

log "Backing up every $INTERVAL_HOURS hours, keeping $KEEP_DAYS days"
# The first backup waits a little, so the database has finished starting.
sleep 60 &
wait $!
while true; do
  backup || true
  prune
  sleep "${INTERVAL_HOURS}h" &
  wait $!
done
