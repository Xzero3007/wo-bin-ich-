"""Official address lists (house coordinates) and their merge with OSM.

The surveying offices of most German states publish every address with a
coordinate ("Hauskoordinaten"). This module reads them, turns them into the
search index's address rows and merges them with OpenStreetMap's addresses:

- an address that both have is kept once (OpenStreetMap's row, so it fits
  the map; a missing postcode or city is filled from the official row);
- an address only the official list has is added;
- an address only OpenStreetMap has is kept and counted in the report
  (new buildings, or a spelling the official list writes otherwise).

Nothing is guessed: an official row keeps its own street, number, town and
coordinate. The states' lists come without a postcode (a city's own list,
like Köln's, has one); then it is taken only from OpenStreetMap addresses
on the same street close by, and left empty when they don't agree.

Several lists can be given (a city's first, then its state's): an address
an earlier list brought counts as known for the later ones.

Sources are described in sources.json; each has a reader below.
"""

import io
import math
import os
import re
import struct
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))

# Same street, same number: an OpenStreetMap address this close to the
# official one is the same address. Two streets of the same name in one
# region (Hauptstraße in two towns) lie further apart.
SAME_ADDRESS_M = 250
# Postcode from OpenStreetMap addresses on the same street within this
# distance; all of the nearest ones must agree.
POSTCODE_M = 400


# --- UTM (ETRS89 / GRS80) to latitude and longitude --------------------------
# Krüger's series (as in Karney 2011), exact to well under a millimetre within
# a UTM zone; the official lists use EPSG:25832 (zone 32) and 25833 (zone 33).

_A = 6378137.0
_F = 1 / 298.257222101  # GRS80
_N = _F / (2 - _F)
_AA = _A / (1 + _N) * (1 + _N ** 2 / 4 + _N ** 4 / 64)
_BETA = (
    _N / 2 - 2 * _N ** 2 / 3 + 37 * _N ** 3 / 96,
    _N ** 2 / 48 + _N ** 3 / 15,
    17 * _N ** 3 / 480,
)
_DELTA = (
    2 * _N - 2 * _N ** 2 / 3 - 2 * _N ** 3,
    7 * _N ** 2 / 3 - 8 * _N ** 3 / 5,
    56 * _N ** 3 / 15,
)


def utm_to_latlon(east, north, zone):
    k0 = 0.9996
    xi = north / (k0 * _AA)
    eta = (east - 500000) / (k0 * _AA)
    xi1, eta1 = xi, eta
    for j, b in enumerate(_BETA, 1):
        xi1 -= b * math.sin(2 * j * xi) * math.cosh(2 * j * eta)
        eta1 -= b * math.cos(2 * j * xi) * math.sinh(2 * j * eta)
    chi = math.asin(math.sin(xi1) / math.cosh(eta1))
    lat = chi + sum(d * math.sin(2 * j * chi) for j, d in enumerate(_DELTA, 1))
    lon0 = math.radians(zone * 6 - 183)
    lon = lon0 + math.atan2(math.sinh(eta1), math.cos(xi1))
    return math.degrees(lat), math.degrees(lon)


# --- Names and numbers -------------------------------------------------------

_STR = re.compile(r"(?<![^\W\d_])([Ss])tr\.")  # "Str." alone or at a word's end
_STR_END = re.compile(r"([a-zäöüß])str\.", re.IGNORECASE)


def expand_street(name):
    """'Venloer Str.' -> 'Venloer Straße', 'Margaretenstr.' -> 'Margaretenstraße'."""
    name = _STR_END.sub(lambda m: m.group(1) + "straße", name)
    return _STR.sub(lambda m: m.group(1) + "traße", name)


def street_key(name):
    """A spelling-tolerant key: 'Venloer Str.', 'Venloer Straße' and
    'venloer-strasse' all give 'venloerstr'."""
    s = name.lower().replace("ß", "ss")
    s = s.replace("strasse", "str")
    return re.sub(r"[^0-9a-zäöü]", "", s)


def number_keys(number):
    """Keys for an OpenStreetMap house number: '15 a' -> {'15a'};
    '15;17' and '15-17' -> {'15', '17', ...} (both houses are there)."""
    keys = set()
    for part in re.split(r"[;,]", number):
        part = re.sub(r"\s+", "", part.lower())
        if not part:
            continue
        keys.add(part)
        if "-" in part:
            keys.update(p for p in part.split("-") if p)
    return keys


def metres(lat1, lon1, lat2, lon2):
    x = math.radians(lon2 - lon1) * math.cos(math.radians((lat1 + lat2) / 2))
    y = math.radians(lat2 - lat1)
    return math.hypot(x, y) * 6371000


# --- Readers -----------------------------------------------------------------
# Each yields dicts: street (as the source writes it), number, city,
# lat, lon, key (the source's own id), same (equal for the entries of one
# address: a list names each building, so an address with three buildings
# comes three times).


_KOELN_MARK = re.compile(r" [A-ZÄÖÜ][a-zäöüß]$")


def read_nrw_gebref(path, wanted):
    """Gebäudereferenzen NRW (ASCII, EPSG:25832), the state's house
    coordinates: 'N;id;quality;land;land name;regbez;regbez name;kreis;
    kreis name;gemeinde;gemeinde name;...;street key;street;number;
    suffix;zone;east;north;date'. `wanted` filters: {'regbez': '3'},
    {'kreis': '315'} (regbez + kreis) or {'gemeinde': '315000'}."""
    regbez = wanted.get("regbez")
    kreis = wanted.get("kreis")
    gemeinde = wanted.get("gemeinde")
    with zipfile.ZipFile(path) as z:
        name = next(n for n in z.namelist() if n.endswith("gebref.txt"))
        with z.open(name) as raw:
            for line in io.TextIOWrapper(raw, encoding="utf-8", newline=""):
                f = line.rstrip("\r\n").split(";")
                if len(f) < 21 or f[0] != "N":
                    continue
                if regbez and f[5] != regbez:
                    continue
                if kreis and f[5] + f[7] != kreis:
                    continue
                if gemeinde and f[5] + f[7] + f[9] != gemeinde:
                    continue
                street = f[14]
                if f[5] + f[7] + f[9] == "315000":
                    # Köln tells apart streets of the same name in towns it
                    # took in by a district mark ('Hauptstr. Zü'); the
                    # street sign has no mark.
                    street = _KOELN_MARK.sub("", street)
                lat, lon = utm_to_latlon(float(f[18]), float(f[19]), int(f[17]))
                yield {
                    "street": street,
                    "number": f[15] + f[16],
                    "city": f[10],
                    "lat": lat,
                    "lon": lon,
                    "key": f[1],
                    "same": (f[5], f[7], f[9], f[13], f[15], f[16]),
                }


# The states' common house-coordinate layout (HK-DE, ZSHH): a header line
# is optional; without one the columns are in this order.
HK_DE_COLUMNS = ["nba", "oid", "qua", "landschl", "land", "regbezschl", "regbez",
                 "kreisschl", "kreis", "gmdschl", "gmd", "ottschl", "ott", "strschl",
                 "str", "hnr", "adz", "zone", "ostwert", "nordwert", "postplz",
                 "postonm", "postonmzus", "postott"]
_GMD_PREFIX = re.compile(r"^(Stadt|Gemeinde|Markt|Flecken|Hansestadt|Kreisstadt|Große Kreisstadt) ")


def read_hk_de(path, wanted):
    """House coordinates in the states' common layout (HK-DE), as Berlin,
    Sachsen and others publish them: a .txt or .csv in a zip, ';'-separated,
    UTM zone in its own column. The postcode only where the file has one
    (postplz); the town from the postal town name, else the municipality
    ('Stadt Chemnitz' -> 'Chemnitz'). `wanted` may set "city" for a
    city-state whose municipalities are districts (Berlin)."""
    city_fixed = wanted.get("city")
    with zipfile.ZipFile(path) as z:
        # The address list is the largest text file (beside it: keys, info).
        name = max((i for i in z.infolist() if i.filename.lower().endswith((".txt", ".csv"))),
                   key=lambda i: i.file_size).filename
        with z.open(name) as raw:
            columns = HK_DE_COLUMNS
            for line in io.TextIOWrapper(raw, encoding="utf-8-sig", newline=""):
                f = line.rstrip("\r\n").split(";")
                if f[0] == "nba":
                    columns = f
                    continue
                r = dict(zip(columns, f))
                if r.get("qua") not in ("A", "B", "C") or not r.get("str") or not r.get("hnr"):
                    continue
                try:
                    lat, lon = utm_to_latlon(float(r["ostwert"]), float(r["nordwert"]), int(r["zone"]))
                except (KeyError, ValueError):
                    continue
                city = city_fixed or r.get("postonm") or _GMD_PREFIX.sub("", r.get("gmd", ""))
                yield {
                    "street": r["str"],
                    "number": r["hnr"] + r.get("adz", ""),
                    "city": city,
                    "postcode": r.get("postplz") or None,
                    "lat": lat,
                    "lon": lon,
                    "key": r["oid"],
                    # One entry per building: the same address on two buildings is one.
                    "same": tuple(r.get(k, "") for k in ("landschl", "regbezschl", "kreisschl", "gmdschl",
                                                         "strschl", "str", "hnr", "adz")),
                }


def _dbf_records(raw):
    """Rows of a dBASE file (a shapefile's attribute table) as dicts of str."""
    head = raw.read(32)
    count, header_len, record_len = struct.unpack("<IHH", head[4:12])
    fields = []
    rest = raw.read(header_len - 32)
    for i in range(0, len(rest) - 1, 32):
        d = rest[i:i + 32]
        if d[0] == 0x0D:
            break
        fields.append((d[:11].split(b"\0")[0].decode("ascii"), d[16]))
    for _ in range(count):
        record = raw.read(record_len)
        if len(record) < record_len:
            break
        if record[:1] == b"*":  # deleted
            continue
        row, pos = {}, 1
        for name, length in fields:
            row[name] = record[pos:pos + length].decode("utf-8", "replace").strip()
            pos += length
        yield row


def read_koeln_adressen(path, wanted):
    """Stadt Köln, 'Adressen Köln' (shapefile; coordinates in its table,
    EPSG:25832). Has the postcode, which the state's list lacks."""
    with zipfile.ZipFile(path) as z:
        name = next(n for n in z.namelist() if n.lower().endswith(".dbf"))
        with z.open(name) as raw:
            for r in _dbf_records(raw):
                if r.get("id_gueltig", "1") not in ("1", ""):
                    continue
                if not r["str_amtl"] or not r["hausnr"] or not r["x_koord"]:
                    continue
                lat, lon = utm_to_latlon(float(r["x_koord"]), float(r["y_koord"]), 32)
                yield {
                    "street": r["str_amtl"],
                    "number": r["hausnr"],
                    "city": "Köln",
                    "postcode": r["plz"] or None,
                    "lat": lat,
                    "lon": lon,
                    "key": r["nummer"],
                    "same": ("koeln", r["nummer"]),
                }


READERS = {"nrw-gebref": read_nrw_gebref, "koeln-adressen": read_koeln_adressen,
           "hk-de": read_hk_de}


def read_source(source, path, wanted):
    reader = READERS.get(source["format"])
    if not reader:
        raise SystemExit(f"no reader for address source format {source['format']!r}")
    return reader(path, wanted)


# --- Merge -------------------------------------------------------------------


class Merge:
    """Merges official addresses into the index rows built from OSM.

    rows: the index's tuples (kind, name, category, street, housenumber,
    postcode, city, lat, lon). Address rows are replaced in place; new
    address rows are appended.
    """

    def __init__(self, rows):
        self.rows = rows
        # (street key, number key) -> [row index] for OSM address rows.
        self.osm = {}
        # street key -> {spelling: count}, OSM's street names (also from
        # streets themselves, so a street without OSM addresses still gets
        # OpenStreetMap's spelling).
        self.spelling = {}
        # street key -> [(lat, lon, postcode)] of OSM addresses with a postcode.
        self.postcodes = {}
        for i, r in enumerate(rows):
            if r[0] == "street" and r[1]:
                self._spell(r[1])
            if r[0] != "address" or not r[3] or not r[4]:
                continue
            sk = street_key(r[3])
            self._spell(r[3])
            for nk in number_keys(r[4]):
                self.osm.setdefault((sk, nk), []).append(i)
            if r[5]:
                self.postcodes.setdefault(sk, []).append((r[7], r[8], r[5]))
        self.osm_total = sum(1 for r in rows if r[0] == "address")
        self.osm_rows = len(rows)
        self.matched_osm = set()
        self.stats = {"in_earlier_list": 0, "both": 0, "added": 0, "postcode_from_osm": 0,
                      "postcode_unknown": 0, "city_filled": 0, "postcode_filled": 0}
        self.seen = set()    # official addresses taken (one per address, not per building)
        self.towns = {}      # city -> [official, already in OSM]
        self.missing = {}    # (city, street) -> numbers added

    def _spell(self, name):
        counts = self.spelling.setdefault(street_key(name), {})
        counts[name] = counts.get(name, 0) + 1

    def street_name(self, official):
        counts = self.spelling.get(street_key(official))
        if counts:
            return max(counts.items(), key=lambda kv: kv[1])[0]
        return expand_street(official)

    def postcode_near(self, sk, lat, lon):
        near = [(metres(lat, lon, a, b), pc) for a, b, pc in self.postcodes.get(sk, ())]
        near = sorted(n for n in near if n[0] <= POSTCODE_M)[:3]
        codes = {pc for _, pc in near}
        return codes.pop() if len(codes) == 1 else None

    def add(self, a):
        if a["same"] in self.seen:
            return
        self.seen.add(a["same"])
        sk = street_key(a["street"])
        nk = re.sub(r"\s+", "", a["number"].lower())
        town = self.towns.setdefault(a["city"], [0, 0])
        for i in self.osm.get((sk, nk), ()):
            r = self.rows[i]
            # A town OpenStreetMap names otherwise is another address (a
            # street that goes on over a town border).
            if r[6] and r[6] != a["city"]:
                continue
            if metres(r[7], r[8], a["lat"], a["lon"]) <= SAME_ADDRESS_M:
                if i < self.osm_rows and i not in self.matched_osm:
                    self.stats["both"] += 1
                    town[0] += 1
                    town[1] += 1
                    self.matched_osm.add(i)
                else:
                    self.stats["in_earlier_list"] += 1
                postcode = r[5] or a.get("postcode")
                city = r[6] or a["city"]
                if postcode != r[5]:
                    self.stats["postcode_filled"] += 1
                if city != r[6]:
                    self.stats["city_filled"] += 1
                self.rows[i] = r[:5] + (postcode, city) + r[7:]
                return
        street = self.street_name(a["street"])
        postcode = a.get("postcode")
        if not postcode:
            postcode = self.postcode_near(sk, a["lat"], a["lon"])
            self.stats["postcode_from_osm" if postcode else "postcode_unknown"] += 1
        row = ("address", None, None, street, a["number"], postcode, a["city"], a["lat"], a["lon"])
        # Later lists (a state's after a city's) see this one as known.
        self.osm.setdefault((sk, nk), []).append(len(self.rows))
        if postcode:
            self.postcodes.setdefault(sk, []).append((a["lat"], a["lon"], postcode))
        self.rows.append(row)
        self.stats["added"] += 1
        town[0] += 1
        self.missing.setdefault((a["city"], street), []).append(a["number"])

    def report(self, sources):
        osm_only = self.osm_total - len(self.matched_osm)
        towns = []
        for city, (official, inosm) in self.towns.items():
            if not official:
                continue
            towns.append({"town": city, "official": official, "in_osm": inosm,
                          "added": official - inosm,
                          "osm_share": round(inosm / official, 3) if official else None})
        towns.sort(key=lambda t: (-t["added"], t["town"]))
        streets = sorted(self.missing.items(), key=lambda kv: -len(kv[1]))[:200]
        return {
            "sources": sources,
            "osm_addresses": self.osm_total,
            "official_addresses": self.stats["both"] + self.stats["added"],
            "in_both": self.stats["both"],
            "added_from_official": self.stats["added"],
            "only_in_osm": osm_only,
            "postcode_from_osm_neighbours": self.stats["postcode_from_osm"],
            "postcode_unknown": self.stats["postcode_unknown"],
            "osm_city_filled": self.stats["city_filled"],
            "osm_postcode_filled": self.stats["postcode_filled"],
            "towns": towns,
            "streets_most_added": [
                {"town": c, "street": s, "added": len(n), "numbers": sorted(n, key=_num_order)[:50]}
                for (c, s), n in streets
            ],
        }


def _num_order(n):
    m = re.match(r"(\d+)(.*)", n)
    return (int(m.group(1)), m.group(2)) if m else (10 ** 9, n)
