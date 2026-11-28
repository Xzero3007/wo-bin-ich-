# Packager

Builds a region's offline files on a home server (made for Unraid, works
with any Docker host) and serves them on the home network. The app fetches
them over home Wi-Fi; nothing is hosted on the internet.

| File | What | Built with |
| --- | --- | --- |
| `map.pmtiles` | vector map (OpenMapTiles schema) | [Planetiler](https://github.com/onthegomap/planetiler) |
| `routing.tar` | walking, bike and car routing tiles | [Valhalla](https://github.com/valhalla/valhalla) (`valhalla_build_tiles`, `valhalla_build_extract`) |
| `search.sqlite` | addresses, streets, localities, nearby places | `index/build_index.py` (pyosmium, SQLite FTS4) |
| `manifest.json` | per region: build time, each file's size and SHA-256 | `scripts/manifest.py` |

Source: the region's OpenStreetMap extract from
[Geofabrik](https://download.geofabrik.de/), downloaded again only when it
changed. Regions are listed in `regions.json` (Köln, Berlin).

## Use

Needs only Docker (on Unraid: built in, no Compose plugin needed).

```sh
cp .env.example .env        # optional: DATA_DIR, PORT
./update.sh koeln           # build and publish Köln, starts the file server
./update.sh berlin          # build and publish Berlin
```

The file server (container `wo-bin-ich-serve`, nginx) answers on
`http://<server>:8088/`; `manifest.json` lists the regions. `compose.yaml`
does the same for those who prefer Docker Compose.

On Unraid: put this folder on a share (for example
`/mnt/user/appdata/wo-bin-ich/repo/packager`) and add `./update.sh koeln` as
a monthly job in the User Scripts plugin.

The first run downloads Planetiler's extra sources (water polygons, Natural
Earth, about 1 GB) into `DATA_DIR/sources`; later runs reuse them.

## Search index

`search.sqlite` holds one table `place` (kind `address`, `street`,
`locality` or `poi`; name, category, street, house number, postcode, city,
lat, lon, `cell`) and an FTS4 table `place_search` over its text
(`remove_diacritics=2`: "koln" finds "Köln"). Nearby places: `cell` is
`floor(lat*100)*100000 + floor(lon*100)`, so the app asks the cells around a
point, then sorts by real distance. Categories (bar, gym, supermarket, …):
`index/categories.json`. Only what Android's own SQLite has is used.

## State

- Tested in a sandbox: `update.sh` end to end with a made-up extract and
  stand-ins for the download, map and routing steps (helper image, index,
  manifest, file server).
- Not tested yet (the sandbox could not pull their images): the `map`
  (Planetiler) and `routing` (Valhalla) steps. Check them on the server
  with `./update.sh koeln`.
- Valhalla's tiles must match the Valhalla version in the app
  (valhalla-mobile); pin `VALHALLA_IMAGE` once the app is built.
