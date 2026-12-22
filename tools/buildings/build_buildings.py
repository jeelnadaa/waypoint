#!/usr/bin/env python3
"""Buildings OpenStreetMap does not have, as offline map tiles (SPEC.md §5.3).

    build_buildings.py plan india            the zoom-6 blocks to build, as JSON for the workflow
    build_buildings.py build india 45/27     every zoom-8 square of one block -> dist/*.pmtiles and dist/cells-45-27.json
    build_buildings.py catalog india         dist/cells-*.json -> dist/buildings.json

Outlines: Google Open Buildings and Microsoft, through Overture Maps, which leaves out what OpenStreetMap already has.
"""
import argparse
import gzip
import hashlib
import json
import math
import pathlib
import re
import sys
import time
import urllib.request

S3 = "overturemaps-us-west-2"
SCHEMA = 1
CELL_ZOOM = 8
BLOCK_ZOOM = 6
TILE_ZOOM = 14
EXTENT = 4096
BUFFER = 64
WORLD = 40075016.685578488
ROOT = pathlib.Path(__file__).resolve().parents[2]
ATTRIBUTION = "Buildings: Google Open Buildings, Microsoft, Overture Maps"


def latest_release() -> str:
    with urllib.request.urlopen(f"https://{S3}.s3.amazonaws.com/?list-type=2&prefix=release/&delimiter=/", timeout=60) as r:
        return sorted(re.findall(r"<Prefix>release/([\d\-.]+)/</Prefix>", r.read().decode()))[-1]


def version_of(release: str) -> int:
    return int(release.split(".")[0].replace("-", ""))


def region(id_: str) -> dict:
    regions = json.loads((ROOT / "tools/routing/regions.json").read_text(encoding="utf-8"))["regions"]
    return next(r for r in regions if r["id"] == id_)


def bounds(z: int, x: int, y: int) -> tuple[float, float, float, float]:
    """west, south, east, north of a tile."""
    n = 1 << z
    lat = lambda row: math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * row / n))))
    return x / n * 360 - 180, lat(y + 1), (x + 1) / n * 360 - 180, lat(y)


def tile_at(z: int, lat: float, lon: float) -> tuple[int, int]:
    n = 1 << z
    return int((lon + 180) / 360 * n), int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n)


def connect(remote: bool = True):
    import duckdb
    db = duckdb.connect()
    db.execute("install spatial; load spatial; set preserve_insertion_order=false")
    if remote:
        db.execute("install httpfs; load httpfs; set s3_region='us-west-2'")
    return db


def country_cells(db, source: str, country: str, bbox: list[float]) -> list[tuple[int, int]]:
    """Zoom-8 squares that touch the country's land."""
    w, s, e, n = bbox
    db.execute(f"""create or replace temp table land as select st_makevalid(geometry) g from read_parquet('{source}', hive_partitioning=1)
        where country = '{country}' and subtype = 'country' and bbox.xmin < {e} and bbox.xmax > {w} and bbox.ymin < {n} and bbox.ymax > {s}""")
    if not db.execute("select count(*) from land").fetchone()[0]:
        raise SystemExit(f"no outline of {country}")
    (x0, y0), (x1, y1) = tile_at(CELL_ZOOM, n, w), tile_at(CELL_ZOOM, s, e)
    cells = []
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            cw, cs, ce, cn = bounds(CELL_ZOOM, x, y)
            if db.execute(f"select bool_or(st_intersects(g, st_makeenvelope({cw},{cs},{ce},{cn}))) from land").fetchone()[0]:
                cells.append((x, y))
    return cells


def fetch(db, source: str, block: tuple[int, int]) -> int:
    """Buildings of one block that OpenStreetMap does not have, projected, with the zoom-8 squares they touch."""
    w, s, e, n = bounds(BLOCK_ZOOM, *block)
    db.execute(f"""create or replace table b as select
            cast(floor((bbox.xmin + 180) / 360 * {1 << CELL_ZOOM}) as int) xa, cast(floor((bbox.xmax + 180) / 360 * {1 << CELL_ZOOM}) as int) xb,
            bbox.ymin s, bbox.ymax n, st_transform(geometry, 'EPSG:4326', 'EPSG:3857', always_xy := true) g
        from read_parquet('{source}', hive_partitioning=1)
        where bbox.xmin < {e} and bbox.xmax > {w} and bbox.ymin < {n} and bbox.ymax > {s} and sources[1].dataset <> 'OpenStreetMap'""")
    return db.execute("select count(*) from b").fetchone()[0]


def cell_tiles(db, x: int, y: int):
    """(tile x, tile y, uncompressed vector tile) of every tile of a square that has buildings."""
    _, s, _, n = bounds(CELL_ZOOM, x, y)
    k = 1 << (TILE_ZOOM - CELL_ZOOM)
    size, half = WORLD / (1 << TILE_ZOOM), WORLD / 2
    db.execute(f"""create or replace temp table t as
        with q as (select g, cast(floor((st_xmin(g) + {half}) / {size}) as int) xa, cast(floor((st_xmax(g) + {half}) / {size}) as int) xb,
                          cast(floor(({half} - st_ymax(g)) / {size}) as int) ya, cast(floor(({half} - st_ymin(g)) / {size}) as int) yb
                   from b where {x} between xa and xb and s < {n} and n > {s})
        select g, cast(u.x as int) x, cast(v.y as int) y from q, unnest(range(xa, xb + 1)) u(x), unnest(range(ya, yb + 1)) v(y)
        where u.x between {x * k} and {x * k + k - 1} and v.y between {y * k} and {y * k + k - 1}""")
    return db.execute(f"""select x, y, count(*), st_asmvt({{'geom': q}}, 'building', {EXTENT}, 'geom') from (
            select x, y, st_asmvtgeom(g, st_extent(st_tileenvelope({TILE_ZOOM}, x, y)), {EXTENT}, {BUFFER}, true) q from t)
        where q is not null group by x, y""").fetchall()


def write_cell(dest: pathlib.Path, x: int, y: int, tiles) -> None:
    from pmtiles.tile import Compression, TileType, zxy_to_tileid
    from pmtiles.writer import Writer
    w, s, e, n = (round(v * 1e7) for v in bounds(CELL_ZOOM, x, y))
    with open(dest, "wb") as f:
        out = Writer(f)
        for id_, data in sorted((zxy_to_tileid(TILE_ZOOM, tx, ty), data) for tx, ty, _, data in tiles):
            out.write_tile(id_, gzip.compress(bytes(data), 9, mtime=0))
        out.finalize({
            "tile_type": TileType.MVT, "tile_compression": Compression.GZIP, "min_zoom": TILE_ZOOM, "max_zoom": TILE_ZOOM,
            "min_lon_e7": w, "min_lat_e7": s, "max_lon_e7": e, "max_lat_e7": n,
            "center_zoom": TILE_ZOOM, "center_lon_e7": (w + e) // 2, "center_lat_e7": (s + n) // 2,
        }, {"name": "Buildings", "attribution": ATTRIBUTION, "vector_layers": [{"id": "building", "fields": {}, "minzoom": TILE_ZOOM, "maxzoom": TILE_ZOOM}]})


def build_block(db, source: str, id_: str, version: int, block: tuple[int, int], cells, out: pathlib.Path, log=print) -> list[dict]:
    out.mkdir(parents=True, exist_ok=True)
    started = time.time()
    log(f"block {block}: {fetch(db, source, block):,} buildings, {time.time() - started:.0f} s")
    done = []
    for x, y in cells:
        tiles = cell_tiles(db, x, y)
        if not tiles:
            continue
        path = out / f"buildings-{id_}-{version}-{x}-{y}.pmtiles"
        write_cell(path, x, y, tiles)
        data = path.read_bytes()
        done.append({"x": x, "y": y, "file": path.name, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(), "count": sum(t[2] for t in tiles)})
        log(f"  square {x}/{y}: {done[-1]['count']:,} in {len(tiles)} tiles, {len(data) / 1e6:.1f} MB, {time.time() - started:.0f} s")
    return done


def catalog(old: dict | None, area: dict) -> dict:
    """[area] put into the published catalog, in place of its older version."""
    areas = [a for a in (old or {}).get("areas", []) if a["id"] != area["id"]] + [area]
    return {"schema": SCHEMA, "areas": sorted(areas, key=lambda a: a["id"])}


def blocks(cells) -> dict[tuple[int, int], list[tuple[int, int]]]:
    k = CELL_ZOOM - BLOCK_ZOOM
    found: dict = {}
    for x, y in sorted(cells):
        found.setdefault((x >> k, y >> k), []).append((x, y))
    return found


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("step", choices=["plan", "build", "catalog"])
    ap.add_argument("region")
    ap.add_argument("block", nargs="?")
    ap.add_argument("--release", help="Overture release (default: the latest)")
    ap.add_argument("--cells", help="JSON list of [x, y] squares of the block (from plan)")
    ap.add_argument("--old", help="published buildings.json to merge with")
    ap.add_argument("--expect", type=int, default=0, help="number of blocks that must be there")
    ap.add_argument("--out", default="dist")
    a = ap.parse_args()
    r, out = region(a.region), pathlib.Path(a.out)
    if a.step == "catalog":
        files = sorted(out.glob("cells-*.json"))
        if len(files) < a.expect:
            sys.exit(f"only {len(files)} of {a.expect} blocks were built")
        cells = sorted((c for f in files for c in json.loads(f.read_text())), key=lambda c: (c["x"], c["y"]))
        if not cells:
            sys.exit("no buildings at all")
        area = {"id": a.region, "name": r["name"], "version": version_of(a.release), "cells": cells}
        old = json.loads(pathlib.Path(a.old).read_text()) if a.old and pathlib.Path(a.old).exists() else None
        (out / "buildings.json").write_text(json.dumps(catalog(old, area), separators=(",", ":")) + "\n")
        print(f"{len(cells)} squares, {sum(c['count'] for c in cells):,} buildings, {sum(c['size'] for c in cells) / 1e9:.2f} GB")
        return
    release = a.release or latest_release()
    db = connect()
    base = f"s3://{S3}/release/{release}"
    if a.step == "plan":
        cells = country_cells(db, f"{base}/theme=divisions/type=division_area/*", r["country"], r["bbox"])
        print(json.dumps({"release": release, "blocks": [{"id": f"{x}/{y}", "name": f"{x}-{y}", "cells": json.dumps(c, separators=(",", ":"))} for (x, y), c in blocks(cells).items()]}))
        return
    x, y = map(int, a.block.split("/"))
    done = build_block(db, f"{base}/theme=buildings/type=building/*", a.region, version_of(release), (x, y), json.loads(a.cells), out,
                       log=lambda m: print(m, flush=True))
    (out / f"cells-{x}-{y}.json").write_text(json.dumps(done))


if __name__ == "__main__":
    main()
