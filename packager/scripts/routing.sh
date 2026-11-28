#!/bin/sh
# Build Valhalla's routing tiles for walking, bike and car, packed into one
# tar file that the app reads offline (valhalla-mobile).
set -eu
region="${REGION:?REGION is not set}"
work="/data/work/valhalla-$region"
rm -rf "$work"
mkdir -p "$work" "/data/out/$region"
valhalla_build_config \
  --mjolnir-tile-dir "$work/tiles" \
  --mjolnir-tile-extract "$work/tiles.tar" \
  --mjolnir-admin "$work/admins.sqlite" \
  > "$work/valhalla.json"
valhalla_build_admins -c "$work/valhalla.json" "/data/work/$region.osm.pbf"
valhalla_build_tiles -c "$work/valhalla.json" "/data/work/$region.osm.pbf"
valhalla_build_extract -c "$work/valhalla.json" -v
mv "$work/tiles.tar" "/data/out/$region/routing.tar"
rm -rf "$work"
ls -l "/data/out/$region/routing.tar"
