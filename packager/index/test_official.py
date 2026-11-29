"""Checks for the address merge: python3 -m unittest discover -s index"""

import unittest

import official


class Names(unittest.TestCase):
    def test_streets(self):
        self.assertEqual(official.expand_street("Venloer Str."), "Venloer Straße")
        self.assertEqual(official.expand_street("Margaretenstr."), "Margaretenstraße")
        self.assertEqual(official.expand_street("Str. des 17. Juni"), "Straße des 17. Juni")
        self.assertEqual(official.street_key("Venloer Str."), official.street_key("Venloer Straße"))

    def test_numbers(self):
        self.assertEqual(official.number_keys("15 A"), {"15a"})
        self.assertEqual(official.number_keys("15-17"), {"15-17", "15", "17"})

    def test_utm(self):
        lat, lon = official.utm_to_latlon(370279.838, 5705335.366, 32)
        self.assertAlmostEqual(lat, 51.484274860, places=7)
        self.assertAlmostEqual(lon, 7.131745305, places=7)


def address(street, number, city, lat, lon, postcode=None):
    return {"street": street, "number": number, "city": city, "lat": lat, "lon": lon,
            "postcode": postcode, "key": "", "same": (street, number, city)}


class Merging(unittest.TestCase):
    def test_merge(self):
        rows = [
            ("address", None, None, "Venloer Straße", "14", "50672", "Köln", 50.9413, 6.9370),
            ("poi", "Kiosk", "kiosk", "Venloer Straße", "15", None, None, 50.9414, 6.9369),
            ("address", None, None, "Neue Straße", "1", None, None, 50.95, 6.95),
        ]
        merge = official.Merge(rows)
        merge.add(address("Venloer Str.", "14", "Köln", 50.9413, 6.9371))   # known
        merge.add(address("Venloer Str.", "15", "Köln", 50.9414, 6.9369))   # only a shop had it
        merge.add(address("Venloer Str.", "15", "Köln", 50.9414, 6.9369))   # second building
        merge.add(address("Venloer Str.", "14", "Pulheim", 50.9425, 6.9395))  # other town, 200 m
        merge.add(address("Venloer Str.", "15", "Wegberg", 51.14, 6.27))     # far away
        added = [r for r in rows[3:]]
        self.assertEqual(len(added), 3)
        self.assertEqual(added[0][3:7], ("Venloer Straße", "15", "50672", "Köln"))
        self.assertEqual(added[2][5], None)  # no neighbour on that street
        report = merge.report(["test"])
        self.assertEqual(report["in_both"], 1)
        self.assertEqual(report["added_from_official"], 3)
        self.assertEqual(report["only_in_osm"], 1)

    def test_village_and_municipality(self):
        # OSM names the village, the official list the municipality: one address.
        rows = [("address", None, None, "Kiefernweg", "5", None, "Vienau", 52.66, 11.38)]
        merge = official.Merge(rows)
        merge.add(address("Kiefernweg", "5", "Kalbe (Milde)", 52.6601, 11.3801))
        self.assertEqual(len(rows), 1)
        self.assertEqual(official.municipality("Kalbe (Milde), Stadt"), "Kalbe (Milde)")
        self.assertEqual(official.municipality("Wittenberg, Lutherstadt"), "Lutherstadt Wittenberg")
        self.assertEqual(official.town_key("Oschersleben (Bode)"), official.town_key("Oschersleben"))

    def test_later_list_sees_earlier(self):
        rows = []
        merge = official.Merge(rows)
        merge.add(address("Hauptstr.", "1", "Köln", 50.9, 7.0, postcode="51143"))
        a = address("Hauptstr.", "1", "Köln", 50.9, 7.0)
        a["same"] = ("other list",)
        merge.add(a)
        self.assertEqual(len(rows), 1)


class HkDe(unittest.TestCase):
    def read(self, text, wanted=None):
        import tempfile
        import zipfile
        with tempfile.NamedTemporaryFile(suffix=".zip") as f:
            with zipfile.ZipFile(f.name, "w") as z:
                z.writestr("info.txt", "x")
                z.writestr("adressen.txt", text)
            return list(official.read_hk_de(f.name, wanted or {}))

    def test_with_header(self):
        rows = self.read(
            "nba;oid;qua;landschl;land;regbezschl;regbez;kreisschl;kreis;gmdschl;gmd;ottschl;ott;"
            "strschl;str;hnr;adz;zone;ostwert;nordwert;postplz;postonm;postonmzus;postott\n"
            "N;DESN1;A;14;Sachsen;5;C;11;C;000;Stadt Chemnitz;0010;Z;01570;Straße der Nationen;112;a;"
            "33;354330.303;5634651.954;09111;Chemnitz;Sachs;Zentrum\n")
        self.assertEqual(rows[0]["number"], "112a")
        self.assertEqual(rows[0]["postcode"], "09111")
        self.assertEqual(rows[0]["city"], "Chemnitz")
        self.assertAlmostEqual(rows[0]["lat"], 50.8452, places=3)

    def test_without_header(self):
        # Berlin: no header, no postcode (field 13 is the street key, not one).
        rows = self.read(
            ";DEBE1;A;11;Berlin;0;;00;;002;Friedrichshain-Kreuzberg;0201;Friedrichshain;10633;"
            "Pauline-Staegemann-Straße;6;;33;392931.938;5820647.869;;;;;;2026-10-01\n",
            {"city": "Berlin"})
        self.assertEqual(rows[0]["postcode"], None)
        self.assertEqual(rows[0]["city"], "Berlin")
        self.assertEqual(rows[0]["street"], "Pauline-Staegemann-Straße")


class OgcGaz(unittest.TestCase):
    def test_line(self):
        import gzip
        import json
        import tempfile
        with tempfile.NamedTemporaryFile(suffix=".jsonl.gz") as f:
            with gzip.open(f.name, "wt", encoding="utf-8") as g:
                g.write(json.dumps({"id": "DEBBAL52", "strassenname": "Am Doll", "hnr": "8", "adz": "A",
                                    "post_plz": "03042", "post_ortsname": "Cottbus",
                                    "gemeindename": "Cottbus", "lat": 51.76, "lon": 14.35}) + "\n")
                g.write(json.dumps({"id": "x", "strassenname": "", "hnr": "1", "lat": 0, "lon": 0}) + "\n")
            rows = list(official.read_ogc_gaz(f.name, {}))
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["number"], "8A")
        self.assertEqual(rows[0]["postcode"], "03042")
        self.assertEqual(rows[0]["city"], "Cottbus")


if __name__ == "__main__":
    unittest.main()
