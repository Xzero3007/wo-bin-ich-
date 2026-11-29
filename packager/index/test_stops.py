"""Checks for the transit stops: python3 -m unittest discover -s index"""

import unittest

from stops import merge_stops, stop_kind


class Kinds(unittest.TestCase):
    def test_kinds(self):
        self.assertEqual(stop_kind({"railway": "station", "station": "subway"}), "ubahn")
        self.assertEqual(stop_kind({"railway": "station", "station": "light_rail"}), "ubahn")
        self.assertEqual(stop_kind({"railway": "halt", "network": "S-Bahn Köln"}), "sbahn")
        self.assertEqual(stop_kind({"railway": "station", "operator": "DB InfraGO"}), "train")
        self.assertEqual(stop_kind({"railway": "tram_stop"}), "tram")
        self.assertEqual(stop_kind({"highway": "bus_stop"}), "bus")
        self.assertEqual(stop_kind({"public_transport": "station", "bus": "yes"}), "bus")
        self.assertIsNone(stop_kind({"public_transport": "platform", "bus": "yes"}))
        self.assertIsNone(stop_kind({"amenity": "cafe"}))

    def test_merge(self):
        found = [
            ("Neumarkt", "tram", {"1"}, 50.9360, 6.9470),
            ("Neumarkt", "tram", {"9"}, 50.9362, 6.9474),
            ("Neumarkt", "bus", {"136"}, 50.9361, 6.9472),
            ("Neumarkt", "tram", set(), 50.9600, 6.9900),
        ]
        out = sorted(merge_stops(found))
        self.assertEqual(len(out), 3)
        trams = [s for s in out if s[1] == "tram" and s[2]]
        self.assertEqual(trams[0][2], "1;9")


if __name__ == "__main__":
    unittest.main()
