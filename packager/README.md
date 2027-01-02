# Packager

Builds a region's offline files on a home server (made for Unraid, works
with any Docker host) and serves them on the home network. The app fetches
them over home Wi-Fi; nothing is hosted on the internet.

| File | What | Built with |
| --- | --- | --- |
| `map.pmtiles` | vector map (OpenMapTiles schema) | [Planetiler](https://github.com/onthegomap/planetiler) |
| `routing.tar` | walking, bike and car routing tiles | [Valhalla](https://github.com/valhalla/valhalla) (`valhalla_build_tiles`, `valhalla_build_extract`) |
| `search.sqlite` | addresses, streets, localities, nearby places | `index/build_index.py` (pyosmium, SQLite FTS4) |
| `addresses.json` | report: which addresses OpenStreetMap lacked, per town and street | `index/official.py` |
| `manifest.json` | per region: build time, each file's size and SHA-256, the sources and their licences | `scripts/manifest.py` |

Sources: the region's OpenStreetMap extract from
[Geofabrik](https://download.geofabrik.de/) and, where a state or city
publishes them openly, its official address lists (`sources.json`); each is
downloaded again only when it changed. Regions are listed in
`regions.json` (Köln, Berlin, every state and all of Germany), with the
address lists that cover them.

Each region has a `level`: `city`, `region`, `state` or `country`. The app
lists its packages grouped by it (cities first, all of Germany last), and a
package that is not shown can be deleted from the phone after a larger one
is loaded. The app switches between the packages on the phone by itself:
it shows the smallest one holding the map's middle. A state entry looks
like this:

```json
"nordrhein-westfalen": {
  "name": "Nordrhein-Westfalen",
  "level": "state",
  "osm": "https://download.geofabrik.de/europe/germany/nordrhein-westfalen-latest.osm.pbf",
  "addresses": [{"source": "nrw-gebref"}]
}
```

Larger levels take far longer and need more memory and disk on the server:
Germany's routing build wants about 16 GB of RAM and 100 GB of free disk.

## Use

Needs only Docker (on Unraid: built in, no Compose plugin needed).

```sh
cp .env.example .env        # optional: DATA_DIR, PORT
./update.sh koeln           # build and publish Köln
./update.sh berlin          # build and publish Berlin
./update.sh nordrhein-westfalen   # a whole state (the names are the keys in regions.json)
./update.sh all             # every region, one after the other
./update.sh deutschland index   # only the search index again (after it failed), map and routing kept
```

The finished files land in `$DATA_DIR/public` (`manifest.json` lists the
regions). The app does not fetch them itself: the hub does, from
the home server's `gc-tv-sync` with the
folder mounted read-only at `/karten`, and every request carries a proof
made with the hub's key (`GET /v1/maps`, `GET /v1/maps/<region>/<file>`).

Only for the app's emergency switch is there still the plain file server
(container `wo-bin-ich-serve`, nginx, no proof, on `http://<server>:8095/`):
`update.sh` starts it only with `SERVE=yes` (in `.env` or in front of the
call). `compose.yaml` holds the same for Docker Compose.

On Unraid: put this folder on a share (for example
`/mnt/user/appdata/wo-bin-ich/repo/packager`) and add `./update.sh koeln` as
a monthly job in the User Scripts plugin.

The build is gentle on the server: it takes at most half the cores and
three quarters of the RAM (`CPUS`, `MEMORY` in `.env`), gives way to other
containers, and running out of memory stops only the build. Map and
routing are built again only when the OpenStreetMap extract changed; the
search index (with the official address lists) is built every time. Run it
at night, for example with the schedule `0 1 1 * *` (the 1st of each month,
1:00).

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

Schema 2 (meta `schema`) adds tables that apps of schema 1 do not read, so
they keep working with a new package:

| Table | What |
| --- | --- |
| `tag` | per place: `cuisine` (OSM `cuisine`, one row per value: `italian;pizza` gives two), `feature` (`vegetarisch`, `vegan`, `aussen`, `24h`, `notaufnahme`, `iata`, `rollstuhl`) and `alt` (`alt_name`, `short_name`, `official_name`, `loc_name`, `name:de`, `iata`) |
| `alt_search` | FTS4 over the other names, docid = the place's id ("BER" finds the airport) |
| `spot` | places without a name: toilets, drinking water, defibrillators, outdoor fitness stations |
| `word` | every word of the names, folded (lower case, no accents), with its count, for the app's typo search |

Places mapped as multipolygons (big airports, hospitals, zoos) are taken
too, from the middle of their outer ways (`relation_places`). ATMs, parcel
lockers, fuel and charging stations without a name take their brand or
operator. Tests: `python3 -m unittest discover -s index` (needs pyosmium for
the build test).

## Complete addresses

OpenStreetMap lacks house numbers in places. The surveying offices publish
every address with a coordinate, so the index merges them in
(`index/official.py`):

- an address both have is kept once, OpenStreetMap's (it fits the map); a
  missing postcode or town is filled in from the official list;
- an address only the official list has is added, with its own street,
  number, town and coordinate; the street is written as OpenStreetMap
  writes it nearby ("Venloer Str." becomes "Venloer Straße");
- an address only OpenStreetMap has stays (new buildings).

Postcodes: the states' lists have none. Köln's own list has them; elsewhere
an added address takes the postcode of OpenStreetMap addresses on the same
street within 400 m when they agree, else it stays empty. Nothing else is
inferred.

The report `addresses.json` (also printed at the end of the index step)
says how many addresses each source had, how many were only in the
official list (per town, and the streets with the most), how many only in
OpenStreetMap, and how many had no postcode.

Köln uses Stadt Köln's "Adressen Köln" (with postcodes) and then the
state's Gebäudereferenzen NRW for the rest of the Regierungsbezirk. A new
region names its lists in `regions.json`:

```json
"addresses": [{"source": "nrw-gebref", "regbez": "3"}]
```

The other states' lists use the common HK-DE text format (`"format":
"hk-de"` in `sources.json`); a region can fix the town name with
`"city"`, as Berlin does. Filters for `nrw-gebref`: `regbez` (1 Düsseldorf, 3 Köln, 5 Münster,
7 Detmold, 9 Arnsberg), `kreis` (regbez + Kreis, e.g. `315` Köln) or
`gemeinde` (e.g. `315000`); none means all of NRW.

### Germany: which states publish house coordinates

Since 9 June 2024 the EU's high-value datasets rule (2023/138) asks the
states to publish addresses openly. As checked in November 2026:

| State | Open house coordinates | In the packager |
| --- | --- | --- |
| Nordrhein-Westfalen | yes, Gebäudereferenzen, dl-de/zero-2.0 | yes (`nrw-gebref`) |
| Köln (city) | yes, Adressen Köln with postcodes, dl-de/zero-2.0 | yes (`koeln-adressen`) |
| Baden-Württemberg | yes, LGL, dl-de/by-2.0 (no postcodes) | yes (`bw-hk`, region `baden-wuerttemberg`) |
| Berlin | yes, LGB gazetteer with postcodes (dl-de/by-2.0), then the Senate's list (dl-de/zero-2.0) | yes (`berlin-gaz`, `berlin-hk`, region `berlin`) |
| Brandenburg | yes, LGB gazetteer (OGC API), dl-de/by-2.0, with postcodes | yes (`brandenburg-hk`, region `brandenburg`) |
| Hamburg | yes, ALKIS Adressen (GML) in the Transparenzportal, dl-de/by-2.0, with postcodes | yes (`hamburg-hk`, region `hamburg`) |
| Hessen | only through the gds.hessen.de shop (cart), no direct link | no |
| Rheinland-Pfalz | yes, LVermGeo, dl-de/by-2.0 | yes (`rlp-hk`, region `rheinland-pfalz`) |
| Saarland | yes, LVGL (OGC API), dl-de/by-2.0, with postcodes | yes (`saarland-hk`, region `saarland`) |
| Sachsen | yes, GeoSN, dl-de/by-2.0, with postcodes | yes (`sachsen-hk`, region `sachsen`) |
| Sachsen-Anhalt | yes, Gebäudereferenzen, dl-de/by-2.0 (no postcodes) | yes (`sachsen-anhalt-hk`, region `sachsen-anhalt`) |
| Schleswig-Holstein | only a WFS (GML, CC BY 4.0), no file download | no |
| Thüringen | only an INSPIRE GML from April 2023 (CC BY 4.0); the current text file is not reachable | no |
| Bayern | not in the open data portal (sold through the ZSHH) | no |
| Bremen | CC BY 4.0 since June 2024, but no download address found | no |
| Mecklenburg-Vorpommern | only an INSPIRE WFS found | no |
| Niedersachsen | not in OpenGeoData.NI | no |

Lists asked page by page from an OGC API (`"kind": "ogc-api"`) are kept
for 20 days before they are asked again; Brandenburg takes about 20
minutes. Hamburg's file carries its date in its name, so the packager asks
the portal (`"kind": "ckan"`) for the newest one.

The nationwide set (HK-DE, BKG/ZSHH) is not open: as checked in November 2026 it is still only for authorities. Each further state
needs its file's host allowed for the build, its format read in
`index/official.py` and its licence checked; then a region (a city, a
state or all of Germany) lists it. Until then such a region still gets
OpenStreetMap's addresses, and the report shows no official count.

## State

- Tested in a sandbox: `update.sh` end to end with a made-up extract and
  stand-ins for the download, map and routing steps (helper image, index,
  manifest, file server).
- Not tested yet (the sandbox could not pull their images): the `map`
  (Planetiler) and `routing` (Valhalla) steps. Check them on the server
  with `./update.sh koeln`.
- Valhalla's tiles must match the Valhalla version in the app
  (valhalla-mobile); pin `VALHALLA_IMAGE` once the app is built.
