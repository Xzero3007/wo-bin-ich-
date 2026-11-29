#!/usr/bin/env python3
"""Download the region's sources: its OpenStreetMap extract from Geofabrik
and the official address lists named in regions.json (sources.json says
where each comes from).

Asks with If-Modified-Since, so an unchanged file is not downloaded again.
"""

import email.utils
import json
import os
import sys
import urllib.error
import urllib.request


def download(url, out, label):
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


def main(region):
    with open("/app/regions.json", encoding="utf-8") as f:
        config = json.load(f)[region]
    with open("/app/sources.json", encoding="utf-8") as f:
        sources = json.load(f)
    download(config["osm"], f"/data/work/{region}.osm.pbf", f"{region}: OpenStreetMap extract")
    for entry in config.get("addresses", []):
        source = sources[entry["source"]]
        download(source["download"], f"/data/work/addresses/{source['file']}",
                 f"{region}: {source['name']}")


if __name__ == "__main__":
    main(os.environ.get("REGION") or sys.argv[1])
