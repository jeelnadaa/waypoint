"""Builds one region's Valhalla routing tiles and the files the app downloads (SPEC.md §7.2).

    python tools/routing/build_region.py monaco --work work --out dist

Runs in GitHub Actions (routing-tiles.yml). Steps: download the region's OpenStreetMap extract (Geofabrik),
build tiles with the official Valhalla image matching the engine inside the app, test a route on them, then gzip
the tile extract, split it into parts under GitHub's 2 GB file limit and write area.json for routing.json.
"""
from __future__ import annotations

import argparse
import datetime
import gzip
import hashlib
import json
import os
import pathlib
import shutil
import subprocess
import time

ROOT = pathlib.Path(__file__).resolve().parents[2]
REGIONS = ROOT / "tools" / "routing" / "regions.json"
# Real driving speeds (motorway ... service road), so that the engine looks for the way that is quickest in real traffic
# and not on empty roads. The same numbers as RoadTimes.kt in the app (a test compares them). For regions with "realSpeeds"
# and not by country code: the extract of India lacks its whole border, so its roads do not know their country.
SPEEDS = ROOT / "tools" / "routing" / "speeds.json"
# Must match the Valhalla inside io.github.rallista:valhalla-mobile (RoutingCatalog.ENGINE_VALHALLA).
VALHALLA = "3.9.2"
IMAGE = f"ghcr.io/valhalla/valhalla:{VALHALLA}"
PART_SIZE = 1_900_000_000  # GitHub release assets must stay under 2 GiB


def region(rid: str) -> dict:
    for r in json.loads(REGIONS.read_text(encoding="utf-8"))["regions"]:
        if r["id"] == rid:
            return r
    raise SystemExit(f"unknown region '{rid}'")


def sha256(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(8 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def valhalla(work: pathlib.Path, script: str) -> str:
    cmd = ["docker", "run", "--rm", "-v", f"{work.resolve()}:/data", "--entrypoint", "/bin/bash", IMAGE, "-c", script]
    return subprocess.run(cmd, check=True, capture_output=True, text=True).stdout


def config_command(r: dict) -> str:
    speeds = " --mjolnir-default-speeds-config /data/speeds.json" if r.get("realSpeeds") else ""
    return ("valhalla_build_config --mjolnir-tile-dir /data/tiles --mjolnir-tile-extract /data/tiles.tar"
            f" --mjolnir-timezone /data/timezones.sqlite --mjolnir-admin /data/admins.sqlite{speeds} > /data/valhalla.json")


def build(r: dict, work: pathlib.Path) -> pathlib.Path:
    work.mkdir(parents=True, exist_ok=True)
    pbf = work / "region.osm.pbf"
    if not pbf.exists():
        print(f"downloading {r['pbf']}", flush=True)
        # The site cannot be reached now and then: try for about a quarter of an hour, and carry on where it stopped.
        part = work / "region.part"
        for wait in (15, 30, 60, 120, 240, 480, None):
            done = subprocess.run(["curl", "-sSfL", "--connect-timeout", "30", "--speed-limit", "10000", "--speed-time", "60",
                                   "-C", "-", "-o", str(part), r["pbf"]]).returncode
            if done == 0:
                break
            if wait is None:
                raise SystemExit(f"could not download {r['pbf']} (curl {done})")
            time.sleep(wait)
        part.rename(pbf)
    shutil.copy(SPEEDS, work / "speeds.json")
    print(f"building tiles with {IMAGE}", flush=True)
    valhalla(work, " && ".join([
        "cd /data",
        config_command(r),
        "valhalla_build_timezones > /data/timezones.sqlite",
        "valhalla_build_admins -c /data/valhalla.json /data/region.osm.pbf",
        "valhalla_build_tiles -c /data/valhalla.json /data/region.osm.pbf",
        "valhalla_build_extract -c /data/valhalla.json -v --overwrite",
    ]))
    return work / "tiles.tar"


def test_route(r: dict, work: pathlib.Path) -> None:
    (a, b) = r["test"]
    req = json.dumps({"locations": [{"lat": a[0], "lon": a[1]}, {"lat": b[0], "lon": b[1]}], "costing": "auto"})
    out = valhalla(work, f"valhalla_service /data/valhalla.json route '{req}'")
    trip = json.loads(out[out.index("{"):]).get("trip")
    if not trip or trip.get("status") != 0:
        raise SystemExit(f"test route failed: {out[:500]}")
    kmh = trip["summary"]["length"] / trip["summary"]["time"] * 3600
    if r.get("maxTestKmh") and kmh > r["maxTestKmh"]:
        raise SystemExit(f"the test route is driven at {kmh:.0f} km/h: the real speeds are missing from the tiles")
    print(f"test route ok: {trip['summary']['length']:.1f} km at {kmh:.0f} km/h", flush=True)


def package(r: dict, tar: pathlib.Path, out: pathlib.Path, version: int, part_size: int = PART_SIZE) -> dict:
    out.mkdir(parents=True, exist_ok=True)
    gz = out / f"routing-{r['id']}-{version}.tar.gz"
    with tar.open("rb") as src, gzip.GzipFile(filename="", mode="wb", fileobj=gz.open("wb"), compresslevel=6, mtime=0) as dst:
        shutil.copyfileobj(src, dst, 8 << 20)
    parts = []
    with gz.open("rb") as f:
        n = 0
        while chunk := f.read(part_size):
            name = f"{gz.name}.{n:02d}"
            (out / name).write_bytes(chunk)
            parts.append({"file": name, "size": len(chunk), "sha256": hashlib.sha256(chunk).hexdigest()})
            n += 1
    gz.unlink()
    area = {
        "id": r["id"], "name": r["name"], "bbox": r["bbox"], "version": version, "valhalla": VALHALLA,
        "tarSize": tar.stat().st_size, "tarSha256": sha256(tar), "parts": parts,
    }
    (out / "area.json").write_text(json.dumps(area, indent=1) + "\n", encoding="utf-8")
    return area


def merge(catalog: dict | None, area: dict) -> dict:
    """routing.json with [area] added or replaced (other regions kept)."""
    areas = [a for a in (catalog or {}).get("areas", []) if a["id"] != area["id"]]
    return {"schema": 1, "areas": sorted(areas + [area], key=lambda a: a["id"])}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("region")
    ap.add_argument("--work", default="work")
    ap.add_argument("--out", default="dist")
    args = ap.parse_args()
    r = region(args.region)
    work = pathlib.Path(args.work)
    tar = build(r, work)
    test_route(r, work)
    valhalla(work, "rm -rf /data/tiles /data/region.osm.pbf")  # free runner disk before packaging (files are root-owned)
    version = int(os.environ.get("TILES_VERSION") or datetime.date.today().strftime("%Y%m%d"))
    area = package(r, tar, pathlib.Path(args.out), version)
    print(f"{r['id']}: tiles {area['tarSize'] / 1e6:.1f} MB, download {sum(p['size'] for p in area['parts']) / 1e6:.1f} MB in {len(area['parts'])} part(s)")


if __name__ == "__main__":
    main()
