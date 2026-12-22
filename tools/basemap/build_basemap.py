#!/usr/bin/env python3
"""Catalog and parts of a country's whole base map for offline use (SPEC.md §4.2). The map itself is made by Planetiler.

    build_basemap.py own india --release 2026-12-16.0 --out dist/own.json   zoom-8 squares that lie in no other country
    build_basemap.py pack india dist/india.pmtiles dist/own.json --out dist
    build_basemap.py catalog dist/area.json --old old/basemap.json --out dist/basemap.json
"""
import argparse
import datetime
import hashlib
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools/buildings"))
import build_buildings as b  # noqa: E402

SCHEMA = 1
PART = 1_900_000_000  # release files are capped at 2 GB
LAYERS = {"aerodrome_label", "aeroway", "boundary", "building", "housenumber", "landcover", "landuse", "mountain_peak", "park", "place",
          "poi", "transportation", "transportation_name", "water", "water_name", "waterway"}


def own_cells(db, source: str, country: str, bbox: list[float]) -> list[list[int]]:
    """Squares with some of the country in them and nothing of any other: there the country's file has the whole picture."""
    cells = b.country_cells(db, source, country, bbox)
    w, s, e, n = bbox
    db.execute(f"""create or replace temp table others as select st_makevalid(geometry) g from read_parquet('{source}', hive_partitioning=1)
        where country <> '{country}' and subtype = 'country' and bbox.xmin < {e} and bbox.xmax > {w} and bbox.ymin < {n} and bbox.ymax > {s}""")
    own = []
    for x, y in cells:
        cw, cs, ce, cn = b.bounds(b.CELL_ZOOM, x, y)
        if not db.execute(f"select coalesce(bool_or(st_intersects(g, st_makeenvelope({cw},{cs},{ce},{cn}))), false) from others").fetchone()[0]:
            own.append([x, y])
    return own


def check(path: pathlib.Path) -> None:
    """The file must have every layer the worlds draw, down to street level."""
    from pmtiles.reader import MmapSource, Reader
    with open(path, "rb") as f:
        r = Reader(MmapSource(f))
        head, meta = r.header(), r.metadata()
    missing = LAYERS - {v["id"] for v in meta["vector_layers"]}
    if missing or head["max_zoom"] != 14 or head["min_zoom"] != 0:
        sys.exit(f"not a full map: missing {sorted(missing)}, zoom {head['min_zoom']}-{head['max_zoom']}")


def split(path: pathlib.Path, name: str, out: pathlib.Path, part: int = PART) -> dict:
    whole, parts = hashlib.sha256(), []
    out.mkdir(parents=True, exist_ok=True)
    with open(path, "rb") as f:
        while True:
            digest, size, file = hashlib.sha256(), 0, f"{name}.{len(parts):02d}"
            with open(out / file, "wb") as o:
                while size < part and (chunk := f.read(min(1 << 22, part - size))):
                    o.write(chunk)
                    digest.update(chunk)
                    whole.update(chunk)
                    size += len(chunk)
            if not size:
                (out / file).unlink()
                break
            parts.append({"file": file, "size": size, "sha256": digest.hexdigest()})
    return {"size": path.stat().st_size, "sha256": whole.hexdigest(), "parts": parts}


def main() -> None:
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="step", required=True)
    for step in ("own", "pack", "catalog"):
        p = sub.add_parser(step)
        p.add_argument("--out", required=True)
        if step == "catalog":
            p.add_argument("area")
            p.add_argument("--old")
        else:
            p.add_argument("region")
        if step == "own":
            p.add_argument("--release")
        if step == "pack":
            p.add_argument("map")
            p.add_argument("own")
            p.add_argument("--version", type=int, default=int(datetime.date.today().strftime("%Y%m%d")))
    a = ap.parse_args()
    out = pathlib.Path(a.out)
    if a.step == "own":
        r = b.region(a.region)
        source = f"s3://{b.S3}/release/{a.release or b.latest_release()}/theme=divisions/type=division_area/*"
        own = own_cells(b.connect(), source, r["country"], r["bbox"]) if "country" in r else []
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(own))
        print(len(own), "squares of its own")
    elif a.step == "pack":
        r, path = b.region(a.region), pathlib.Path(a.map)
        check(path)
        area = {"id": a.region, "name": r["name"], "bbox": r["bbox"], "version": a.version,
                **split(path, f"basemap-{a.region}-{a.version}.pmtiles", out), "own": json.loads(pathlib.Path(a.own).read_text())}
        (out / "area.json").write_text(json.dumps(area))
        print(f"{area['size'] / 1e9:.2f} GB in {len(area['parts'])} parts")
    else:
        old = json.loads(pathlib.Path(a.old).read_text()) if a.old and pathlib.Path(a.old).exists() else None
        out.write_text(json.dumps(b.catalog(old, json.loads(pathlib.Path(a.area).read_text())), separators=(",", ":")) + "\n")


if __name__ == "__main__":
    main()
