#!/usr/bin/env bash
# Backup off-site (PLAN-V2 §10.5): dump de Postgres + volúmenes de Garage con restic.
# Requiere: RESTIC_REPOSITORY y RESTIC_PASSWORD (y credenciales del destino) en el entorno,
# y HEALTHCHECK_URL opcional (healthchecks.io) para alertar si el job no corre.
# Uso (cron diario): cd /opt/vtt && ./infra/backup/backup.sh
set -euo pipefail
COMPOSE="docker compose -f docker-compose.prod.yml --env-file .env"
MIN_DUMP_BYTES="${MIN_DUMP_BYTES:-1024}"

[ -n "${HEALTHCHECK_URL:-}" ] && curl -fsS -m 10 "$HEALTHCHECK_URL/start" >/dev/null || true
trap '[ -n "${HEALTHCHECK_URL:-}" ] && curl -fsS -m 10 "$HEALTHCHECK_URL/fail" >/dev/null || true' ERR

tmp="$(mktemp)"; trap 'rm -f "$tmp"' EXIT
$COMPOSE exec -T postgres pg_dump -Fc -U vtt vtt > "$tmp"
size=$(wc -c < "$tmp")
[ "$size" -ge "$MIN_DUMP_BYTES" ] || { echo "Dump sospechosamente pequeño ($size bytes)" >&2; exit 1; }

restic backup --stdin --stdin-filename vtt.dump < "$tmp"
# Garage: única copia de mapas y tokens (replication_factor = 1)
restic backup /var/lib/docker/volumes/vtt_garage_meta /var/lib/docker/volumes/vtt_garage_data
restic forget --keep-daily 7 --keep-weekly 4 --keep-monthly 3 --prune

[ -n "${HEALTHCHECK_URL:-}" ] && curl -fsS -m 10 "$HEALTHCHECK_URL" >/dev/null || true
echo "Backup OK ($size bytes de dump)."
