"""Transit stops for the map's symbols (no osmium needed, so it can be tested)."""

# Transit stops for the map's symbols, from most to least important.
STOP_KINDS = ("train", "sbahn", "ubahn", "tram", "bus")


def stop_kind(tags):
    """What kind of stop an object is, or None. Platforms and stop positions
    are left out: the station or stop itself stands for them."""
    railway = tags.get("railway")
    station = tags.get("station")
    if railway in ("station", "halt") or tags.get("public_transport") == "station":
        if station in ("subway", "light_rail") or tags.get("subway") == "yes" or tags.get("light_rail") == "yes":
            return "ubahn"
        words = " ".join(tags.get(k, "") for k in ("network", "operator", "name", "description")).lower()
        if "s-bahn" in words:
            return "sbahn"
        if railway in ("station", "halt") or tags.get("train") == "yes":
            return "train"
        if tags.get("tram") == "yes":
            return "tram"
        if tags.get("bus") == "yes" or tags.get("amenity") == "bus_station":
            return "bus"
        return None
    if railway == "tram_stop":
        return "tram"
    if tags.get("highway") == "bus_stop":
        return "bus"
    return None


def merge_stops(found):
    """One stop per name and kind within 200 m: a stop's platforms, poles and
    the station area come together as one point."""
    out = []
    groups = {}
    for name, kind, lines, lat, lon in found:
        here = groups.setdefault((name, kind), [])
        for g in here:
            if abs(g["lat"] - lat) < 0.0018 and abs(g["lon"] - lon) < 0.0028:
                g["n"] += 1
                g["lat"] += (lat - g["lat"]) / g["n"]
                g["lon"] += (lon - g["lon"]) / g["n"]
                g["lines"] |= lines
                break
        else:
            here.append({"lat": lat, "lon": lon, "n": 1, "lines": set(lines)})
    for (name, kind), gs in groups.items():
        for g in gs:
            out.append((name, kind, ";".join(sorted(g["lines"], key=lambda r: (len(r), r))), g["lat"], g["lon"]))
    return out
