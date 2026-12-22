import hashlib
import json
import pathlib
import sys

import mapbox_vector_tile
import pytest
from pmtiles.reader import MmapSource, Reader

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import build_buildings as b

LAT, LON = 22.72, 75.86  # Indore


def box(lat, lon, d=0.0001):
    return f"POLYGON(({lon - d} {lat - d},{lon + d} {lat - d},{lon + d} {lat + d},{lon - d} {lat + d},{lon - d} {lat - d}))"


@pytest.fixture(scope="module")
def db():
    return b.connect(remote=False)


def source(db, path, rows):
    db.execute("create or replace table src(geometry geometry, dataset varchar)")
    db.executemany("insert into src values (st_geomfromtext(?), ?)", rows)
    db.execute(f"""copy (select st_setcrs(geometry, 'OGC:CRS84') geometry, [{{'dataset': dataset}}] sources,
        {{'xmin': st_xmin(geometry), 'xmax': st_xmax(geometry), 'ymin': st_ymin(geometry), 'ymax': st_ymax(geometry)}} bbox from src) to '{path.as_posix()}'""")
    return path.as_posix()


def features(path, tile):
    with open(path, "rb") as f:
        data = Reader(MmapSource(f)).get(b.TILE_ZOOM, *tile)
    import gzip
    return mapbox_vector_tile.decode(gzip.decompress(data))["building"]["features"] if data else []


def build(db, tmp_path, rows, cells):
    return b.build_block(db, source(db, tmp_path / "in.parquet", rows), "india", 20261216, b.tile_at(b.BLOCK_ZOOM, LAT, LON), cells, tmp_path / "out", log=lambda m: None)


def test_a_building_lands_where_it_stands_and_openstreetmap_ones_are_left_out(db, tmp_path):
    cell = b.tile_at(b.CELL_ZOOM, LAT, LON)
    done = build(db, tmp_path, [(box(LAT, LON), "Google Open Buildings"), (box(LAT + 0.0005, LON), "Microsoft ML Buildings"), (box(LAT, LON + 0.0005), "OpenStreetMap")], [cell])
    assert [(c["x"], c["y"], c["count"]) for c in done] == [(*cell, 2)]
    path = tmp_path / "out" / done[0]["file"]
    assert done[0]["file"] == f"buildings-india-20261216-{cell[0]}-{cell[1]}.pmtiles"
    assert done[0]["size"] == path.stat().st_size and done[0]["sha256"] == hashlib.sha256(path.read_bytes()).hexdigest()
    tile = b.tile_at(b.TILE_ZOOM, LAT, LON)
    found = features(path, tile)
    assert len(found) == 2
    # Tile units back to a position: within two metres of the real corner.
    w, s, e, n = b.bounds(b.TILE_ZOOM, *tile)
    corners = [(w + x / 4096 * (e - w), s + y / 4096 * (n - s)) for f in found for x, y in f["geometry"]["coordinates"][0]]
    assert min(abs(x - (LON - 0.0001)) + abs(y - (LAT - 0.0001)) for x, y in corners) < 0.00002


def test_a_building_on_a_border_is_in_both_squares(db, tmp_path):
    x, y = b.tile_at(b.CELL_ZOOM, LAT, LON)
    _, _, east, _ = b.bounds(b.CELL_ZOOM, x, y)
    done = build(db, tmp_path, [(box(LAT, east), "Google Open Buildings")], [(x, y), (x + 1, y)])
    assert [(c["x"], c["count"]) for c in done] == [(x, 1), (x + 1, 1)]


def test_the_file_says_what_it_is(db, tmp_path):
    cell = b.tile_at(b.CELL_ZOOM, LAT, LON)
    done = build(db, tmp_path, [(box(LAT, LON), "Google Open Buildings")], [cell])
    with open(tmp_path / "out" / done[0]["file"], "rb") as f:
        r = Reader(MmapSource(f))
        head, meta = r.header(), r.metadata()
    assert (head["min_zoom"], head["max_zoom"]) == (14, 14)
    assert head["min_lon_e7"] / 1e7 <= LON <= head["max_lon_e7"] / 1e7 and head["min_lat_e7"] / 1e7 <= LAT <= head["max_lat_e7"] / 1e7
    assert "Google" in meta["attribution"] and meta["vector_layers"][0]["id"] == "building"


def test_empty_squares_are_left_out(db, tmp_path):
    x, y = b.tile_at(b.CELL_ZOOM, LAT, LON)
    assert build(db, tmp_path, [(box(LAT, LON), "OpenStreetMap")], [(x, y)]) == []


def test_the_country_is_cut_into_blocks(db, tmp_path):
    db.execute(f"copy (select st_geomfromtext('{box(LAT, LON, 1.0)}') geometry, 'IN' country, 'country' subtype, {{'xmin': 74.8, 'xmax': 76.9, 'ymin': 21.7, 'ymax': 23.8}} bbox) to '{(tmp_path / 'land.parquet').as_posix()}'")
    cells = b.country_cells(db, (tmp_path / "land.parquet").as_posix(), "IN", [68.0, 6.5, 97.5, 35.7])
    assert b.tile_at(b.CELL_ZOOM, LAT, LON) in cells and 4 <= len(cells) <= 9
    cut = b.blocks(cells)
    assert sorted(c for part in cut.values() for c in part) == sorted(cells)
    assert all((x >> 2, y >> 2) == k for k, part in cut.items() for x, y in part)


def test_the_catalog_keeps_other_countries():
    old = {"schema": 1, "areas": [{"id": "india", "version": 1}, {"id": "monaco", "version": 1}]}
    new = b.catalog(old, {"id": "india", "version": 2})
    assert [(a["id"], a["version"]) for a in new["areas"]] == [("india", 2), ("monaco", 1)]
    assert b.catalog(None, {"id": "india", "version": 2})["schema"] == 1
    assert b.version_of("2026-12-16.0") == 20261216
