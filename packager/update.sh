#!/bin/sh
# Build and publish one region with plain Docker (no Compose needed):
#   ./update.sh koeln
# Starts the file server too, if it is not running yet.
# For Unraid's User Scripts, e.g. monthly: /path/to/packager/update.sh koeln
set -eu
cd "$(dirname "$0")"
[ -f .env ] && set -a && . ./.env && set +a
REGION="${1:-${REGION:-koeln}}"
DATA_DIR="${DATA_DIR:-/mnt/user/appdata/wo-bin-ich}"
PORT="${PORT:-8088}"
VALHALLA_IMAGE="${VALHALLA_IMAGE:-ghcr.io/valhalla/valhalla:latest}"
PLANETILER_IMAGE="${PLANETILER_IMAGE:-ghcr.io/onthegomap/planetiler:latest}"
mkdir -p "$DATA_DIR/out/$REGION" "$DATA_DIR/public"

step() { echo "== $REGION: $1"; }
run() { docker run --rm -v "$DATA_DIR:/data" -e "REGION=$REGION" "$@"; }

step "build helper image"
docker build -q -f index/Dockerfile -t wo-bin-ich-packager .

step fetch
run wo-bin-ich-packager /app/fetch.py

step map
run "$PLANETILER_IMAGE" \
  "--osm-path=/data/work/$REGION.osm.pbf" \
  "--output=/data/out/$REGION/map.pmtiles" \
  --download --download-dir=/data/sources --tmpdir=/data/tmp --force

step routing
run -v "$PWD/scripts:/scripts:ro" --entrypoint /bin/sh "$VALHALLA_IMAGE" /scripts/routing.sh

step index
run wo-bin-ich-packager /app/index/build_index.py \
  "/data/work/$REGION.osm.pbf" "/data/out/$REGION/search.sqlite" "$REGION"

step publish
run wo-bin-ich-packager /app/manifest.py

if ! docker ps --format '{{.Names}}' | grep -qx wo-bin-ich-serve; then
  step "start file server on port $PORT"
  docker rm -f wo-bin-ich-serve >/dev/null 2>&1 || true
  docker run -d --name wo-bin-ich-serve --restart unless-stopped \
    -p "$PORT:80" -v "$DATA_DIR/public:/usr/share/nginx/html:ro" nginx:1.27-alpine >/dev/null
fi
echo "== $REGION: done, see http://<this-server>:$PORT/manifest.json"
