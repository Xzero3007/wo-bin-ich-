#!/bin/sh
# Build and publish one region with plain Docker (no Compose needed):
#   ./update.sh koeln
#   ./update.sh all        (every region in regions.json; Germany takes long)
#   ./update.sh deutschland index   (only the search index and publishing,
#                          with the files already downloaded: after a failed
#                          index step, without building map and routing again)
# The maps go out through gc-tv-sync to the hub (it proves who asks). The
# plain file server (nginx, no proof) starts only with SERVE=yes, in .env or
# in front of the call (SERVE=yes sh ./update.sh koeln), for the app's
# emergency switch.
# For Unraid's User Scripts, e.g. monthly: /path/to/packager/update.sh koeln
set -eu
cd "$(dirname "$0")"
[ -f .env ] && set -a && . ./.env && set +a
REGION="${1:-${REGION:-koeln}}"
ONLY="${2:-}"
# "./update.sh all" builds every region in regions.json, one after the other.
if [ "$REGION" = all ]; then
  for r in $(sed -n 's/^  "\([a-z0-9-]*\)": {$/\1/p' regions.json); do
    "$0" "$r" || echo "== $r failed, going on with the next"
  done
  exit 0
fi
DATA_DIR="${DATA_DIR:-/mnt/user/appdata/wo-bin-ich}"
PORT="${PORT:-8095}"
VALHALLA_IMAGE="${VALHALLA_IMAGE:-ghcr.io/valhalla/valhalla:latest}"
PLANETILER_IMAGE="${PLANETILER_IMAGE:-ghcr.io/onthegomap/planetiler:latest}"
mkdir -p "$DATA_DIR/out/$REGION" "$DATA_DIR/public"

# Gentle on the server: the build takes at most CPUS cores and MEMORY of
# RAM (defaults: half the cores, three quarters of the RAM), and gives way
# to other containers when they need the CPU. Running out of MEMORY stops
# only the build, never other programs on the server.
cores=$(nproc)
CPUS="${CPUS:-$(( cores > 3 ? cores / 2 : 2 ))}"
MEMORY="${MEMORY:-$(awk '/MemTotal/ { printf "%dg", $2 * 0.75 / 1048576 }' /proc/meminfo)}"

START=$(date +%s)
LAST=$START
# Prints how long the previous step took, then names the next one.
step() {
  now=$(date +%s)
  [ "$now" -gt "$START" ] && echo "   (took $(( (now - LAST) / 60 )) min $(( (now - LAST) % 60 )) s)"
  LAST=$now
  echo "== $REGION: $1"
}
run() {
  docker run --rm --cpus="$CPUS" --cpu-shares=256 --memory="$MEMORY" --memory-swap="$MEMORY" \
    -v "$DATA_DIR:/data" -e "REGION=$REGION" -e "CPUS=$CPUS" "$@"
}
# Map and routing are built again only when the OpenStreetMap extract
# changed since they were made (a stamp beside them); the search index is
# always built, as the official address lists change on their own.
pbf_stamp() { stat -c '%Y-%s' "$DATA_DIR/work/$REGION.osm.pbf" 2>/dev/null || echo none; }
fresh() { [ -f "$DATA_DIR/out/$REGION/$1" ] && [ "$(cat "$DATA_DIR/out/$REGION/.$1.from" 2>/dev/null)" = "$(pbf_stamp)" ]; }
made() { pbf_stamp > "$DATA_DIR/out/$REGION/.$1.from"; }

step "build helper image"
docker build -q -f index/Dockerfile -t wo-bin-ich-packager .

if [ "$ONLY" != index ]; then
step "fetch: download the OpenStreetMap extract (only if newer)"
run wo-bin-ich-packager /app/fetch.py

if fresh map.pmtiles; then
  step "map: unchanged extract, kept"
else
  step "map: build the map (several minutes; long lines of progress)"
  run "$PLANETILER_IMAGE" \
    "--osm-path=/data/work/$REGION.osm.pbf" \
    "--output=/data/out/$REGION/map.pmtiles" \
    "--threads=$CPUS" \
    --download --download-dir=/data/sources --tmpdir=/data/tmp --force
  made map.pmtiles
fi

if fresh routing.tar; then
  step "routing: unchanged extract, kept"
else
  step "routing: build walking, bike and car routing (several minutes)"
  run -v "$PWD/scripts:/scripts:ro" --entrypoint /bin/sh "$VALHALLA_IMAGE" /scripts/routing.sh
  made routing.tar
fi
fi

step "index: addresses and places for search (shows objects read)"
status=0
run wo-bin-ich-packager /app/index/build_index.py \
  "/data/work/$REGION.osm.pbf" "/data/out/$REGION/search.sqlite" "$REGION" || status=$?
if [ "$status" -ne 0 ]; then
  [ "$status" -eq 137 ] && echo "== $REGION: index stopped: the server ran out of memory"
  echo "== $REGION: index failed (exit $status); map and routing are kept: ./update.sh $REGION index"
  exit 1
fi

step "publish: hand the files to the file server"
run wo-bin-ich-packager /app/manifest.py

if [ "${SERVE:-no}" = yes ] && ! docker ps --format '{{.Names}}' | grep -qx wo-bin-ich-serve; then
  step "start file server on port $PORT"
  docker rm -f wo-bin-ich-serve >/dev/null 2>&1 || true
  docker run -d --name wo-bin-ich-serve --restart unless-stopped \
    -p "$PORT:80" -v "$DATA_DIR/public:/usr/share/nginx/html:ro" nginx:1.27-alpine >/dev/null
fi
step done
echo "   all in $(( ($(date +%s) - START) / 60 )) min; files in $DATA_DIR/public (the hub gets them through gc-tv-sync)"
