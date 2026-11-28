#!/usr/bin/env python3
"""Publish a region's finished files for the app.

Copies data/out/<region>/ to data/public/<region>/ and writes
data/public/manifest.json: per region its name, build time and each file's
size and SHA-256, so the app downloads only what changed and checks it.
"""

import hashlib
import json
import os
import shutil
import sys
import time

FILES = ["map.pmtiles", "routing.tar", "search.sqlite"]


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def main(region):
    with open("/app/regions.json", encoding="utf-8") as f:
        regions = json.load(f)
    src = f"/data/out/{region}"
    missing = [n for n in FILES if not os.path.isfile(os.path.join(src, n))]
    if missing:
        sys.exit(f"{region}: missing {', '.join(missing)}; nothing published")
    dst = f"/data/public/{region}"
    tmp = dst + ".part"
    shutil.rmtree(tmp, ignore_errors=True)
    shutil.copytree(src, tmp)
    shutil.rmtree(dst, ignore_errors=True)
    os.replace(tmp, dst)

    path = "/data/public/manifest.json"
    manifest = {"schema": 1, "regions": {}}
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            manifest = json.load(f)
    manifest["regions"][region] = {
        "name": regions[region]["name"],
        "built": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "files": {
            n: {"size": os.path.getsize(os.path.join(dst, n)), "sha256": sha256(os.path.join(dst, n))}
            for n in FILES
        },
        "attribution": "© OpenStreetMap contributors, ODbL",
    }
    with open(path + ".part", "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
    os.replace(path + ".part", path)
    print(json.dumps(manifest["regions"][region], ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main(os.environ.get("REGION") or sys.argv[1])
