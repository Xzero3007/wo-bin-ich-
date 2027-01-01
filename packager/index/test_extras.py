"""Checks for cuisine, other names and the schema 2 tables: python3 -m unittest discover -s index"""

import os
import sqlite3
import tempfile
import unittest

import extras

HAS_OSMIUM = True
try:
    import build_index
except ImportError:  # pyosmium missing: only the plain checks run
    HAS_OSMIUM = False


class Facts(unittest.TestCase):
    def test_cuisines(self):
        self.assertEqual(extras.cuisines({"cuisine": "Italian; pizza;italian"}), ["italian", "pizza"])
        self.assertEqual(extras.cuisines({"cuisine": "ice cream"}), ["ice_cream"])
        self.assertEqual(extras.cuisines({}), [])

    def test_alt_names(self):
        tags = {"name": "Flughafen Berlin Brandenburg", "short_name": "BER", "iata": "BER",
                "alt_name": "Willy Brandt;BER", "official_name": "Flughafen Berlin Brandenburg"}
        self.assertEqual(extras.alt_names(tags), ["Willy Brandt", "BER"])

    def test_features(self):
        tags = {"amenity": "hospital", "emergency": "yes", "diet:vegan": "only", "opening_hours": "24/7"}
        self.assertEqual(extras.features(tags), ["vegan", "24h", "notaufnahme"])
        self.assertEqual(extras.features({"aeroway": "aerodrome", "iata": "CGN"}), ["iata"])
        self.assertEqual(extras.features({"amenity": "fire_station", "emergency": "yes"}), [])

    def test_name_for(self):
        self.assertEqual(extras.name_for("atm", {"operator": "Sparkasse"}), "Sparkasse")
        self.assertEqual(extras.name_for("parcel_locker", {"brand": "DHL Packstation"}), "DHL Packstation")
        self.assertIsNone(extras.name_for("restaurant", {"brand": "X"}))

    def test_words(self):
        self.assertEqual(extras.words("Café Köln-Süd 2000"), ["cafe", "koln"])
        self.assertEqual(extras.fold("Straße"), "straße")


OSM = """<?xml version='1.0' encoding='UTF-8'?>
<osm version="0.6">
 <node id="1" lat="52.52" lon="13.40">
  <tag k="amenity" v="restaurant"/><tag k="name" v="Trattoria Roma"/>
  <tag k="cuisine" v="italian;pizza"/><tag k="outdoor_seating" v="yes"/>
 </node>
 <node id="2" lat="52.53" lon="13.41"><tag k="amenity" v="toilets"/></node>
 <node id="3" lat="52.54" lon="13.42"><tag k="amenity" v="atm"/><tag k="operator" v="Sparkasse"/></node>
 <node id="4" lat="52.55" lon="13.43"><tag k="amenity" v="police"/><tag k="name" v="Polizeiabschnitt 1"/></node>
 <node id="5" lat="52.56" lon="13.44"><tag k="leisure" v="fitness_station"/></node>
 <node id="10" lat="52.35" lon="13.48"/>
 <node id="11" lat="52.35" lon="13.52"/>
 <node id="12" lat="52.37" lon="13.52"/>
 <node id="13" lat="52.37" lon="13.48"/>
 <way id="100"><nd ref="10"/><nd ref="11"/><nd ref="12"/><nd ref="13"/><nd ref="10"/></way>
 <relation id="1000">
  <member type="way" ref="100" role="outer"/>
  <tag k="type" v="multipolygon"/><tag k="aeroway" v="aerodrome"/>
  <tag k="name" v="Flughafen Berlin Brandenburg"/><tag k="iata" v="BER"/><tag k="short_name" v="BER"/>
 </relation>
</osm>
"""


@unittest.skipUnless(HAS_OSMIUM, "pyosmium missing")
class Build(unittest.TestCase):
    def test_build(self):
        with tempfile.TemporaryDirectory() as d:
            src = os.path.join(d, "test.osm")
            with open(src, "w", encoding="utf-8") as f:
                f.write(OSM)
            out = os.path.join(d, "search.sqlite")
            build_index.build(src, out, "")
            db = sqlite3.connect(out)
            self.assertEqual(db.execute("SELECT value FROM meta WHERE key = 'schema'").fetchone()[0], "2")
            pois = dict(db.execute("SELECT name, category FROM place WHERE kind = 'poi'").fetchall())
            self.assertEqual(pois["Flughafen Berlin Brandenburg"], "airport")
            self.assertEqual(pois["Sparkasse"], "atm")
            self.assertEqual(pois["Polizeiabschnitt 1"], "police")
            ber = db.execute("SELECT id, lat, lon FROM place WHERE category = 'airport'").fetchone()
            self.assertAlmostEqual(ber[1], 52.36, places=1)
            # Found by its other name, through the second text index.
            self.assertEqual(db.execute("SELECT docid FROM alt_search WHERE alt_search MATCH 'ber'").fetchone()[0], ber[0])
            roma = db.execute("SELECT id FROM place WHERE name = 'Trattoria Roma'").fetchone()[0]
            tags = set(db.execute("SELECT key, value FROM tag WHERE place = ?", (roma,)).fetchall())
            self.assertEqual(tags, {("cuisine", "italian"), ("cuisine", "pizza"), ("feature", "aussen")})
            self.assertEqual(sorted(db.execute("SELECT category FROM spot").fetchall()), [("fitness_outdoor",), ("toilets",)])
            words = dict(db.execute("SELECT w, n FROM word").fetchall())
            self.assertIn("trattoria", words)
            self.assertIn("flughafen", words)
            # What a version 1 app asks still works.
            self.assertEqual(db.execute("SELECT count(*) FROM place_search WHERE place_search MATCH 'name:tratt*'").fetchone()[0], 1)


if __name__ == "__main__":
    unittest.main()
