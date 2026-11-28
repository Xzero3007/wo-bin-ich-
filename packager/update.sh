#!/bin/sh
# Build and publish one region: ./update.sh koeln
# For Unraid's User Scripts, e.g. monthly: cd /path/to/packager && ./update.sh koeln
set -eu
cd "$(dirname "$0")"
export REGION="${1:-${REGION:-koeln}}"
[ -f .env ] && set -a && . ./.env && set +a && export REGION="${1:-$REGION}"
mkdir -p "${DATA_DIR:-./data}/out/$REGION" "${DATA_DIR:-./data}/public"
docker compose --profile build build fetch
for step in fetch map routing index publish; do
  echo "== $REGION: $step"
  docker compose --profile build run --rm "$step"
done
echo "== $REGION: done"
