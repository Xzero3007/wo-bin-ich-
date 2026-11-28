#!/usr/bin/env python3
"""Download the region's OpenStreetMap extract from Geofabrik.

Asks with If-Modified-Since, so an unchanged extract is not downloaded again.
"""

import email.utils
import json
import os
import sys
import urllib.error
import urllib.request


def main(region):
    with open("/app/regions.json", encoding="utf-8") as f:
        url = json.load(f)[region]["osm"]
    os.makedirs("/data/work", exist_ok=True)
    out = f"/data/work/{region}.osm.pbf"
    request = urllib.request.Request(url, headers={"User-Agent": "wo-bin-ich-packager"})
    if os.path.isfile(out):
        request.add_header("If-Modified-Since", email.utils.formatdate(os.path.getmtime(out), usegmt=True))
    try:
        with urllib.request.urlopen(request, timeout=60) as answer, open(out + ".part", "wb") as f:
            while block := answer.read(1 << 20):
                f.write(block)
    except urllib.error.HTTPError as e:
        if e.code == 304:
            print(f"{region}: extract unchanged")
            return
        raise
    os.replace(out + ".part", out)
    print(f"{region}: {os.path.getsize(out) // (1 << 20)} MB downloaded")


if __name__ == "__main__":
    main(os.environ.get("REGION") or sys.argv[1])
