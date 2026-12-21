"""Downloads and verifies a published region's tiles.tar (default: the Monaco test region).

    python tools/routing/fetch_test_tiles.py app/src/androidTest/assets/routing-monaco.tar

CI runs this before the emulator tests (the emulator has no internet): the same checks as the app
(each part's SHA-256, then the unpacked tiles' size and SHA-256).
"""
import hashlib
import json
import os
import sys
import urllib.request
import zlib

BASE = "https://github.com/jeelnadaa/waypoint/releases/download/routing/"


def fetch(url: str) -> bytes:
    with urllib.request.urlopen(url, timeout=120) as r:
        return r.read()


def main(dest: str, region: str = "monaco") -> None:
    catalog = json.loads(fetch(BASE + "routing.json"))
    area = next(a for a in catalog["areas"] if a["id"] == region)
    gz = zlib.decompressobj(16 + zlib.MAX_WBITS)
    tar = bytearray()
    for part in area["parts"]:
        data = fetch(BASE + part["file"])
        if len(data) != part["size"] or hashlib.sha256(data).hexdigest() != part["sha256"]:
            raise SystemExit(f"{part['file']} is damaged")
        tar += gz.decompress(data)
    tar += gz.flush()
    if len(tar) != area["tarSize"] or hashlib.sha256(tar).hexdigest() != area["tarSha256"]:
        raise SystemExit("tiles do not match the catalog")
    os.makedirs(os.path.dirname(dest) or ".", exist_ok=True)
    with open(dest, "wb") as f:
        f.write(tar)
    print(f"{region}: {len(tar)} bytes of tiles (version {area['version']}) -> {dest}")


if __name__ == "__main__":
    main(*sys.argv[1:])
