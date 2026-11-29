#!/usr/bin/env python3
"""Download the region's sources: its OpenStreetMap extract from Geofabrik
and the official address lists named in regions.json (sources.json says
where each comes from).

Asks with If-Modified-Since, so an unchanged file is not downloaded again.
"""

import email.utils
import gzip
import http.client
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

# An address list asked page by page is asked again after this many days.
OGC_MAX_AGE_DAYS = 20
OGC_PAGE = 10000
# The fields kept from each feature of an OGC API address list.
OGC_FIELDS = ("id", "strassenschluessel", "strassenname", "hnr", "adz", "post_plz",
              "post_ortsname", "gemeindename", "gemeindeschluessel")


def download(url, out, label):
    if isinstance(url, dict):
        url = url["download"]
    os.makedirs(os.path.dirname(out), exist_ok=True)
    request = urllib.request.Request(url, headers={"User-Agent": "wo-bin-ich-packager"})
    if os.path.isfile(out):
        request.add_header("If-Modified-Since", email.utils.formatdate(os.path.getmtime(out), usegmt=True))
    try:
        with urllib.request.urlopen(request, timeout=60) as answer, open(out + ".part", "wb") as f:
            while block := answer.read(1 << 20):
                f.write(block)
    except urllib.error.HTTPError as e:
        if e.code == 304:
            print(f"{label}: unchanged")
            return
        raise
    os.replace(out + ".part", out)
    print(f"{label}: {os.path.getsize(out) // (1 << 20)} MB downloaded")


def fetch_ogc(source, out, label):
    """Asks an OGC API Features collection page by page and keeps one JSON
    line per address (only the fields the index needs), gzipped."""
    if os.path.isfile(out) and time.time() - os.path.getmtime(out) < OGC_MAX_AGE_DAYS * 86400:
        print(f"{label}: asked less than {OGC_MAX_AGE_DAYS} days ago, kept")
        return
    os.makedirs(os.path.dirname(out), exist_ok=True)
    page_size = source.get("page", OGC_PAGE)
    query = dict(source.get("query", {}), f="json", limit=page_size)
    # Our field name -> the service's, where it names them otherwise.
    names = {k: source.get("fields", {}).get(k, k) for k in OGC_FIELDS}
    offset = count = 0
    with gzip.open(out + ".part", "wt", encoding="utf-8") as f:
        while True:
            url = source["download"] + "?" + urllib.parse.urlencode(dict(query, offset=offset))
            for attempt in range(4):
                try:
                    request = urllib.request.Request(url, headers={"User-Agent": "wo-bin-ich-packager"})
                    with urllib.request.urlopen(request, timeout=180) as answer:
                        page = json.load(answer)
                    break
                except (OSError, http.client.HTTPException, ValueError):
                    if attempt == 3:
                        raise
                    time.sleep(10 * (attempt + 1))
            features = page.get("features", [])
            for feature in features:
                p = feature.get("properties", {})
                row = {k: str(p[n]) for k, n in names.items() if p.get(n) not in (None, "")}
                if row.get("post_plz"):
                    row["post_plz"] = row["post_plz"].zfill(5)
                row["lon"], row["lat"] = feature["geometry"]["coordinates"][:2]
                f.write(json.dumps(row, ensure_ascii=False) + "\n")
            count += len(features)
            offset += page_size
            if len(features) < page_size:
                break
            print(f"{label}: {count:,} addresses so far", flush=True)
    os.replace(out + ".part", out)
    print(f"{label}: {count:,} addresses")


def fetch_ckan(source, out, label):
    """Asks a CKAN open-data portal for the newest file of a dataset whose
    file name carries its date (Hamburg's ALKIS addresses), then downloads
    that file."""
    request = urllib.request.Request(source["ckan_search"], headers={"User-Agent": "wo-bin-ich-packager"})
    with urllib.request.urlopen(request, timeout=60) as answer:
        result = json.load(answer)["result"]
    pattern = re.compile(source["resource_match"])
    found = sorted((m.group(1), r["url"]) for p in result["results"] for r in p.get("resources", [])
                   if (m := pattern.search(r.get("url", ""))))
    if not found:
        raise SystemExit(f"{label}: no file matching {source['resource_match']!r} in the portal")
    download(found[-1][1], out, f"{label} ({found[-1][0]})")


def main(region):
    with open("/app/regions.json", encoding="utf-8") as f:
        config = json.load(f)[region]
    with open("/app/sources.json", encoding="utf-8") as f:
        sources = json.load(f)
    download(config["osm"], f"/data/work/{region}.osm.pbf", f"{region}: OpenStreetMap extract")
    for entry in config.get("addresses", []):
        source = sources[entry["source"]]
        get = {"ogc-api": fetch_ogc, "ckan": fetch_ckan}.get(source.get("kind"), download)
        get(source, f"/data/work/addresses/{source['file']}", f"{region}: {source['name']}")


if __name__ == "__main__":
    main(os.environ.get("REGION") or sys.argv[1])
