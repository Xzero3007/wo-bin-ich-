#!/bin/sh
# Build Valhalla's routing tiles for walking, bike and car, packed into one
# tar file that the app reads offline (valhalla-mobile).
# Valhalla talks a lot (and lists every country missing from a regional
# extract as an "error"); its output goes to a log, and only a short
# summary or, on failure, the end of the log is shown.
set -eu
region="${REGION:?REGION is not set}"
work="/data/work/valhalla-$region"
log="/data/work/valhalla-$region.log"
rm -rf "$work"
mkdir -p "$work" "/data/out/$region"
: > "$log"

quiet() {
  echo "   $1"
  shift
  if ! "$@" >> "$log" 2>&1; then
    echo "   failed; last lines of $log:"
    tail -n 30 "$log"
    exit 1
  fi
}

valhalla_build_config \
  --mjolnir-tile-dir "$work/tiles" \
  --mjolnir-tile-extract "$work/tiles.tar" \
  --mjolnir-admin "$work/admins.sqlite" \
  --mjolnir-concurrency "${CPUS:-2}" \
  > "$work/valhalla.json"
quiet "borders" valhalla_build_admins -c "$work/valhalla.json" "/data/work/$region.osm.pbf"
quiet "roads and paths" valhalla_build_tiles -c "$work/valhalla.json" "/data/work/$region.osm.pbf"
quiet "pack" valhalla_build_extract -c "$work/valhalla.json" -v
mv "$work/tiles.tar" "/data/out/$region/routing.tar"
rm -rf "$work"
warnings=$(grep -c '\[WARN\]' "$log" || true)
echo "   routing.tar: $(du -h "/data/out/$region/routing.tar" | cut -f1) ($warnings Valhalla warnings in $log, usually harmless)"
