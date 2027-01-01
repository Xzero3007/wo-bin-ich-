"""What the index keeps about a place beyond its name and address.

The app's overviews and its search for kinds of food ("italienisch")
need a few more facts from OpenStreetMap: the cuisine, other names a place
goes by ("BER", "Hbf"), some features (vegetarian, outdoor seating, open
around the clock, emergency room) and the places that have no name at all
(toilets, drinking water, defibrillators). Kept in tables of their own, so
older apps read the package as before.
"""

import re
import unicodedata

# Places without a name that are still worth listing: kept in the spot table.
SPOT_CATEGORIES = {"toilets", "drinking_water", "defibrillator", "fitness_outdoor"}

# Places that often have no name of their own but a brand or operator
# ("Sparkasse", "DHL Packstation"): that stands in for the name.
BRAND_NAMED = {"atm", "bank", "parcel_locker", "charging", "fuel", "bike_rental", "post", "car_rental"}

ALT_KEYS = ("alt_name", "short_name", "official_name", "loc_name", "name:de", "iata")

_SPLIT = re.compile(r"[;,]")
_WORD = re.compile(r"[^\w]+")


def name_for(category, tags):
    """The name to index, or None: the place's own name, else its brand or operator."""
    name = tags.get("name")
    if name:
        return name
    if category in BRAND_NAMED:
        return tags.get("brand") or tags.get("operator")
    return None


def cuisines(tags):
    """The cuisine values, one each: "italian;pizza" gives italian and pizza."""
    raw = tags.get("cuisine") or ""
    out = []
    for v in _SPLIT.split(raw):
        v = v.strip().lower().replace(" ", "_")
        if v and v not in out and len(v) <= 40:
            out.append(v)
    return out


def alt_names(tags):
    """Other names the place goes by, without its own name."""
    own = (tags.get("name") or "").strip().lower()
    out = []
    for key in ALT_KEYS:
        for v in (tags.get(key) or "").split(";"):
            v = v.strip()
            if v and v.lower() != own and v not in out:
                out.append(v)
    return out


def features(tags):
    """Features the app can filter on."""
    out = []
    if tags.get("diet:vegetarian") in ("yes", "only"):
        out.append("vegetarisch")
    if tags.get("diet:vegan") in ("yes", "only"):
        out.append("vegan")
    if tags.get("outdoor_seating") == "yes":
        out.append("aussen")
    if (tags.get("opening_hours") or "").strip() == "24/7":
        out.append("24h")
    if tags.get("emergency") == "yes" and tags.get("amenity") in ("hospital", "clinic", "doctors"):
        out.append("notaufnahme")
    if tags.get("aeroway") == "aerodrome" and tags.get("iata"):
        out.append("iata")  # an airport with scheduled flights: listed first
    if tags.get("wheelchair") == "yes":
        out.append("rollstuhl")
    return out


def place_tags(tags):
    """(key, value) pairs for the tag table."""
    return ([("cuisine", c) for c in cuisines(tags)]
            + [("feature", f) for f in features(tags)]
            + [("alt", a) for a in alt_names(tags)])


def fold(text):
    """Lower case without accents, as the app folds what is typed: "Köln" gives "koln"."""
    decomposed = unicodedata.normalize("NFKD", text.lower())
    return "".join(ch for ch in decomposed if not unicodedata.combining(ch))


def words(text):
    """The words of a name for the typo search: 4 to 30 letters, not only digits."""
    if not text:
        return []
    return [w for w in _WORD.split(fold(text)) if 4 <= len(w) <= 30 and not w.isdigit() and "_" not in w]
