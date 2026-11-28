#!/usr/bin/env python3
"""Build the offline search index for one region.

Reads an OpenStreetMap extract (.osm.pbf) and writes an SQLite file with
addresses, named streets, localities and places of interest (bars, gyms,
supermarkets, ...), so the app can search and list nearby places without
a network.

Only SQLite features that Android's built-in SQLite has are used (FTS4,
plain indexes), so the app needs no SQLite of its own.

Usage: build_index.py <input.osm.pbf> <output.sqlite> [region-id]
"""

import json
import math
import os
import sqlite3
import sys
import time

import osmium

HERE = os.path.dirname(os.path.abspath(__file__))
SCHEMA_VERSION = 1
# One grid cell is 0.01 degrees (about 1.1 km north-south). Nearby searches
# look at the cells around a point, then measure the real distance.
CELL = 100


def cell_of(lat, lon):
    return math.floor(lat * CELL) * 100000 + math.floor(lon * CELL)


LOCALITY = {"city", "town", "village", "suburb", "quarter", "neighbourhood", "hamlet"}


class Collector:
    def __init__(self, categories):
        self.categories = categories
        self.rows = []
        self.streets = {}

    def take(self, tags, lat, lon):
        name = tags.get("name")
        category = None
        for key in ("amenity", "shop", "leisure", "tourism", "railway", "public_transport"):
            value = tags.get(key)
            if value:
                category = self.categories.get(f"{key}={value}")
                if category:
                    break
        street = tags.get("addr:street")
        number = tags.get("addr:housenumber")
        postcode = tags.get("addr:postcode")
        city = tags.get("addr:city")
        if category and name:
            self.rows.append(("poi", name, category, street, number, postcode, city, lat, lon))
        elif street and number:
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
CREATE VIRTUAL TABLE place_search USING fts4 (
    content="place", name, street, housenumber, postcode, city,
    tokenize=unicode61 "remove_diacritics=2"
);
"""


def build(source, target, region):
    with open(os.path.join(HERE, "categories.json"), encoding="utf-8") as f:
        categories = json.load(f)
    collector = Collector(categories)
    started = time.monotonic()
    # Locations are kept for every node (ways need them), but only objects
    # with one of these keys reach Python: that skips millions of bare nodes.
    keys = ("addr:housenumber", "highway", "place", "amenity", "shop", "leisure",
            "tourism", "railway", "public_transport")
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
    print(f"  {seen:,} objects read in {int(time.monotonic() - started)} s, writing index", flush=True)

    rows = collector.rows
    for (name, _), (postcode, lat, lon) in collector.streets.items():
        rows.append(("street", name, None, name, None, postcode, None, lat, lon))

    tmp = target + ".part"
    if os.path.exists(tmp):
        os.remove(tmp)
    db = sqlite3.connect(tmp)
    db.executescript(SCHEMA)
    db.executemany(
        "INSERT INTO place (kind, name, category, street, housenumber, postcode, city, lat, lon, cell)"
        " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        (r + (cell_of(r[7], r[8]),) for r in rows),
    )
    db.execute("INSERT INTO place_search (place_search) VALUES ('rebuild')")
    db.execute("INSERT INTO place_search (place_search) VALUES ('optimize')")
    db.executemany(
        "INSERT INTO meta VALUES (?, ?)",
        [
            ("schema", str(SCHEMA_VERSION)),
            ("region", region),
            ("built", time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())),
            ("cell", str(CELL)),
            ("attribution", "© OpenStreetMap contributors, ODbL"),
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
