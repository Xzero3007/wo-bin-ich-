#!/usr/bin/env python3
"""Build the offline search index for one region.

Reads an OpenStreetMap extract (.osm.pbf) and writes an SQLite file with
addresses, named streets, localities and places of interest (bars, gyms,
supermarkets, ...), so the app can search and list nearby places without
a network.

Only SQLite features that Android's built-in SQLite has are used (FTS4,
plain indexes), so the app needs no SQLite of its own.

When regions.json lists official address lists for the region, they are
merged in (index/official.py) and a report of what OpenStreetMap lacked is
written beside the index as addresses.json.

Usage: build_index.py <input.osm.pbf> <output.sqlite> [region-id]
Official address files are read from ADDRESS_DIR (default
/data/work/addresses), as fetch.py stores them.
"""

import gc
import json
import math
import os
import sqlite3
import sys
import time

import osmium

import extras
import official


def _intern(value):
    return sys.intern(value) if value else value
from stops import merge_stops, stop_kind

HERE = os.path.dirname(os.path.abspath(__file__))
# 2: tables tag, alt_search, spot and word (cuisine, other names, places
# without a name, the typo search). Version 1 apps read it as before.
SCHEMA_VERSION = 2
# One grid cell is 0.01 degrees (about 1.1 km north-south). Nearby searches
# look at the cells around a point, then measure the real distance.
CELL = 100


def cell_of(lat, lon):
    return math.floor(lat * CELL) * 100000 + math.floor(lon * CELL)


# The keys a place's kind is read from, in this order.
POI_KEYS = ("amenity", "shop", "leisure", "tourism", "aeroway", "office", "emergency", "railway", "public_transport")

LOCALITY = {"city", "town", "village", "suburb", "quarter", "neighbourhood", "hamlet"}



class Collector:
    def __init__(self, categories):
        self.categories = categories
        self.rows = []
        self.streets = {}
        self.stops = []
        # (row index, key, value) for the tag table; places without a name.
        self.tags = []
        self.spots = []

    def take(self, tags, lat, lon):
        name = tags.get("name")
        kind = stop_kind(tags)
        if kind and name:
            refs = {r.strip() for r in tags.get("route_ref", "").replace(",", ";").split(";") if r.strip()}
            self.stops.append((name, kind, refs, lat, lon))
        category = None
        for key in POI_KEYS:
            value = tags.get(key)
            if value:
                category = self.categories.get(f"{key}={value}")
                if category:
                    break
        # Street, postcode and town repeat thousands of times: one copy
        # each (Germany has tens of millions of rows).
        street = _intern(tags.get("addr:street"))
        number = tags.get("addr:housenumber")
        postcode = _intern(tags.get("addr:postcode"))
        city = _intern(tags.get("addr:city"))
        poi_name = extras.name_for(category, tags) if category else None
        if category and poi_name:
            index = len(self.rows)
            for key, value in extras.place_tags(tags):
                self.tags.append((index, key, value))
            self.rows.append(("poi", poi_name, category, street, number, postcode, city, lat, lon))
        else:
            if category in extras.SPOT_CATEGORIES:
                self.spots.append((category, lat, lon))
            if street and number:
                self.rows.append(("address", None, None, street, number, postcode, city, lat, lon))
        place = tags.get("place")
        if place in LOCALITY and name:
            self.rows.append(("locality", name, place, None, None, tags.get("postal_code"), None, lat, lon))

    def node(self, n):
        if not n.tags or not n.location.valid():
            return
        self.take(n.tags, n.location.lat, n.location.lon)

    def way(self, w):
        if not w.tags:
            return
        points = [(nd.lat, nd.lon) for nd in w.nodes if nd.location.valid()]
        if not points:
            return
        lat = sum(p[0] for p in points) / len(points)
        lon = sum(p[1] for p in points) / len(points)
        tags = w.tags
        highway = tags.get("highway")
        name = tags.get("name")
        if highway and name and highway not in ("platform", "bus_stop", "proposed", "construction"):
            # One entry per street name and grid cell: a long street gets a few,
            # two streets of the same name in different towns stay apart.
            mid = points[len(points) // 2]
            key = (name, cell_of(mid[0], mid[1]))
            self.streets.setdefault(key, (tags.get("postal_code"), mid[0], mid[1]))
            return
        self.take(tags, lat, lon)


def relation_places(source, categories):
    """Named places mapped as multipolygons (big airports, hospitals, zoos):
    (tags, lat, lon), the middle taken from up to 20 points of each outer way.

    Three quick passes over the file: the relations, their outer ways, the
    points of those ways. Only these ids reach Python."""
    wanted = {}
    for r in osmium.FileProcessor(source, osmium.osm.RELATION).with_filter(osmium.filter.KeyFilter(*POI_KEYS)):
        tags = r.tags
        if tags.get("type") != "multipolygon" or not tags.get("name"):
            continue
        if not any(categories.get(f"{k}={tags.get(k)}") for k in POI_KEYS if tags.get(k)):
            continue
        outer = [m.ref for m in r.members if m.type == "w" and m.role in ("outer", "")]
        if outer:
            wanted[r.id] = ({t.k: t.v for t in tags}, outer)
    if not wanted:
        return []
    way_ids = {w for _, outer in wanted.values() for w in outer}
    way_nodes = {}
    for w in osmium.FileProcessor(source, osmium.osm.WAY).with_filter(osmium.filter.IdFilter(way_ids)):
        refs = [n.ref for n in w.nodes]
        step = max(1, len(refs) // 20)
        way_nodes[w.id] = refs[::step]
    node_ids = {n for refs in way_nodes.values() for n in refs}
    where = {}
    for n in osmium.FileProcessor(source, osmium.osm.NODE).with_filter(osmium.filter.IdFilter(node_ids)):
        if n.location.valid():
            where[n.id] = (n.location.lat, n.location.lon)
    out = []
    for tags, outer in wanted.values():
        points = [where[n] for w in outer for n in way_nodes.get(w, []) if n in where]
        if points:
            out.append((tags, sum(p[0] for p in points) / len(points), sum(p[1] for p in points) / len(points)))
    return out


SCHEMA = """
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
CREATE TABLE place (
    id INTEGER PRIMARY KEY,
    kind TEXT NOT NULL,          -- address, street, locality, poi
    name TEXT,
    category TEXT,               -- poi: bar, gym, ...; locality: city, suburb, ...
    street TEXT,
    housenumber TEXT,
    postcode TEXT,
    city TEXT,
    lat REAL NOT NULL,
    lon REAL NOT NULL,
    cell INTEGER NOT NULL
);
CREATE INDEX place_cell ON place (cell, category);
-- Since schema 2: places of one kind far around (airports within 300 km).
CREATE INDEX place_poi ON place (category, lat) WHERE kind = 'poi';
-- Transit stops for the map's symbols: kind train, sbahn, ubahn, tram or
-- bus; lines from route_ref, ";"-separated.
CREATE TABLE stop (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    kind TEXT NOT NULL,
    lines TEXT,
    lat REAL NOT NULL,
    lon REAL NOT NULL
);
CREATE INDEX stop_lat ON stop (lat, lon);
CREATE VIRTUAL TABLE place_search USING fts4 (
    content="place", name, street, housenumber, postcode, city,
    tokenize=unicode61 "remove_diacritics=2"
);
-- Since schema 2. Facts about a place: key cuisine (italian, pizza, ...),
-- feature (vegetarisch, vegan, aussen, 24h, notaufnahme, rollstuhl) or
-- alt (another name: "BER", "Hbf").
CREATE TABLE tag (place INTEGER NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL);
CREATE INDEX tag_value ON tag (key, value, place);
CREATE INDEX tag_place ON tag (place);
-- The other names, searchable; docid is the place's id.
CREATE VIRTUAL TABLE alt_search USING fts4 (names, tokenize=unicode61 "remove_diacritics=2");
-- Places without a name: toilets, drinking water, defibrillators.
CREATE TABLE spot (
    id INTEGER PRIMARY KEY,
    category TEXT NOT NULL,
    lat REAL NOT NULL,
    lon REAL NOT NULL,
    cell INTEGER NOT NULL
);
CREATE INDEX spot_cell ON spot (cell, category);
-- Every word of the names (folded: lower case, no accents) and how often
-- it occurs, for the app's typo search.
CREATE TABLE word (w TEXT PRIMARY KEY, n INTEGER NOT NULL) WITHOUT ROWID;
"""


def load_sources():
    with open(os.path.join(HERE, "..", "sources.json"), encoding="utf-8") as f:
        return json.load(f)


def region_config(region):
    path = os.path.join(HERE, "..", "regions.json")
    if not region or not os.path.isfile(path):
        return {}
    with open(path, encoding="utf-8") as f:
        return json.load(f).get(region, {})


def print_report(r):
    print(f"  addresses: OpenStreetMap {r['osm_addresses']:,}, official {r['official_addresses']:,}, "
          f"in both {r['in_both']:,}, added {r['added_from_official']:,}, "
          f"only in OpenStreetMap {r['only_in_osm']:,}")
    print(f"  added without postcode: {r['postcode_unknown']:,} "
          f"(postcode from OpenStreetMap neighbours: {r['postcode_from_osm_neighbours']:,})")
    for t in r["towns"][:10]:
        print(f"    {t['town']}: {t['added']:,} of {t['official']:,} addresses were missing")


def write_extras(db, collector, rows):
    """The schema 2 tables: tags, other names, places without a name, words."""
    db.executemany("INSERT INTO tag (place, key, value) VALUES (?, ?, ?)",
                   ((i + 1, k, v) for i, k, v in collector.tags))
    alt = {}
    for i, k, v in collector.tags:
        if k == "alt":
            alt.setdefault(i + 1, []).append(v)
    db.executemany("INSERT INTO alt_search (docid, names) VALUES (?, ?)",
                   ((pid, " ; ".join(names)) for pid, names in alt.items()))
    db.executemany("INSERT INTO spot (category, lat, lon, cell) VALUES (?, ?, ?, ?)",
                   ((c, lat, lon, cell_of(lat, lon)) for c, lat, lon in collector.spots))
    counts = {}
    seen_streets = set()
    for r in rows:
        kind, name, street, city = r[0], r[1], r[3], r[6]
        texts = [name] if kind != "address" else []
        # Street and town names repeat on every address: counted once each.
        for t in (street, city):
            if t and t not in seen_streets:
                seen_streets.add(t)
                texts.append(t)
        for t in texts:
            for w in extras.words(t):
                counts[w] = counts.get(w, 0) + 1
    for names in alt.values():
        for t in names:
            for w in extras.words(t):
                counts[w] = counts.get(w, 0) + 1
    db.executemany("INSERT INTO word (w, n) VALUES (?, ?)", sorted(counts.items()))
    print(f"  {len(collector.tags):,} tags, {len(alt):,} places with other names, "
          f"{len(collector.spots):,} places without a name, {len(counts):,} words", flush=True)
    db.execute("INSERT INTO alt_search (alt_search) VALUES ('optimize')")


def build(source, target, region):
    with open(os.path.join(HERE, "categories.json"), encoding="utf-8") as f:
        categories = json.load(f)
    collector = Collector(categories)
    started = time.monotonic()
    # Locations are kept for every node (ways need them), but only objects
    # with one of these keys reach Python: that skips millions of bare nodes.
    keys = ("addr:housenumber", "highway", "place") + POI_KEYS
    processor = (
        osmium.FileProcessor(source, osmium.osm.NODE | osmium.osm.WAY)
        .with_locations()
        .with_filter(osmium.filter.KeyFilter(*keys))
    )
    seen = 0
    for obj in processor:
        if obj.is_node():
            collector.node(obj)
        else:
            collector.way(obj)
        seen += 1
        if seen % 200000 == 0:
            print(f"  {seen:,} objects read, {int(time.monotonic() - started)} s", flush=True)
    print(f"  {seen:,} objects read in {int(time.monotonic() - started)} s", flush=True)
    # The node locations osmium kept for the ways take gigabytes for Germany:
    # let them go before the address lists are merged.
    obj = processor = None
    gc.collect()
    areas = relation_places(source, categories)
    for tags, lat, lon in areas:
        collector.take(tags, lat, lon)
    print(f"  {len(areas):,} places mapped as areas, writing index", flush=True)

    rows = collector.rows
    for (name, _), (postcode, lat, lon) in collector.streets.items():
        rows.append(("street", name, None, name, None, postcode, None, lat, lon))

    sources = load_sources()
    used = [sources["osm"]]
    entries = region_config(region).get("addresses", [])
    if entries:
        merge = official.Merge(rows)
        for entry in entries:
            source = sources[entry["source"]]
            path = os.path.join(os.environ.get("ADDRESS_DIR", "/data/work/addresses"), source["file"])
            print(f"  merging {source['name']}", flush=True)
            for address in official.read_source(source, path, entry):
                merge.add(address)
            used.append(source)
        report = merge.report([s["name"] for s in used])
        with open(os.path.join(os.path.dirname(os.path.abspath(target)), "addresses.json"), "w",
                  encoding="utf-8") as f:
            json.dump(report, f, ensure_ascii=False, indent=1)
        print_report(report)

    tmp = target + ".part"
    if os.path.exists(tmp):
        os.remove(tmp)
    db = sqlite3.connect(tmp)
    db.executescript(SCHEMA)
    # The id is the row's place in the list (from 1): the tag table refers to it.
    db.executemany(
        "INSERT INTO place (id, kind, name, category, street, housenumber, postcode, city, lat, lon, cell)"
        " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        ((i + 1,) + r + (cell_of(r[7], r[8]),) for i, r in enumerate(rows)),
    )
    write_extras(db, collector, rows)
    stops = merge_stops(collector.stops)
    db.executemany("INSERT INTO stop (name, kind, lines, lat, lon) VALUES (?, ?, ?, ?, ?)", stops)
    print(f"  {len(stops):,} stops", flush=True)
    db.execute("INSERT INTO place_search (place_search) VALUES ('rebuild')")
    db.execute("INSERT INTO place_search (place_search) VALUES ('optimize')")
    db.executemany(
        "INSERT INTO meta VALUES (?, ?)",
        [
            ("schema", str(SCHEMA_VERSION)),
            ("region", region),
            ("built", time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())),
            ("cell", str(CELL)),
            ("attribution", "; ".join(s["attribution"].replace("{year}", time.strftime("%Y"))
                                      for s in used)),
            ("sources", json.dumps([{k: s[k] for k in ("name", "by", "licence", "licence_url", "url")}
                                    for s in used], ensure_ascii=False)),
        ],
    )
    db.commit()
    db.execute("VACUUM")
    db.close()
    os.replace(tmp, target)

    counts = {}
    for r in rows:
        counts[r[0]] = counts.get(r[0], 0) + 1
    print(f"index {region}: " + ", ".join(f"{k} {v}" for k, v in sorted(counts.items())))


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    build(sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else "")
