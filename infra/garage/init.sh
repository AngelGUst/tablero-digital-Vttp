#!/usr/bin/env sh
# Paso único tras el primer arranque de Garage: permite la lectura pública
# (modo website) del bucket de assets. Es idempotente.
# Uso: ./infra/garage/init.sh [servicio-compose] [bucket]
set -eu
SERVICE="${1:-garage}"
BUCKET="${2:-vtt-assets}"
MSYS_NO_PATHCONV=1 docker compose exec -T "$SERVICE" /garage bucket website --allow "$BUCKET"
echo "Lectura pública habilitada para el bucket '$BUCKET'."
