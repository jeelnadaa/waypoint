import hashlib
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import build_basemap as m
import build_buildings as b


def test_parts_put_together_are_the_file(tmp_path):
    data = bytes(range(256)) * 41
    (tmp_path / "x").write_bytes(data)
    got = m.split(tmp_path / "x", "basemap-india-1.pmtiles", tmp_path / "out", part=4_000)
    assert [p["file"] for p in got["parts"]] == [f"basemap-india-1.pmtiles.{i:02d}" for i in range(3)]
    assert b"".join((tmp_path / "out" / p["file"]).read_bytes() for p in got["parts"]) == data
    assert got["size"] == len(data) and got["sha256"] == hashlib.sha256(data).hexdigest()
    assert all(hashlib.sha256((tmp_path / "out" / p["file"]).read_bytes()).hexdigest() == p["sha256"] for p in got["parts"])
    assert sorted(f.name for f in (tmp_path / "out").iterdir()) == [p["file"] for p in got["parts"]]


def test_an_exact_multiple_leaves_no_empty_part(tmp_path):
    (tmp_path / "x").write_bytes(b"a" * 8_000)
    assert [p["size"] for p in m.split(tmp_path / "x", "n", tmp_path / "o", part=4_000)["parts"]] == [4_000, 4_000]


def test_border_squares_are_not_its_own(tmp_path):
    db = b.connect(remote=False)
    def land(name, w, e):
        return (f"select st_geomfromtext('POLYGON(({w} 20,{e} 20,{e} 26,{w} 26,{w} 20))') geometry, '{name}' country, 'country' subtype, "
                f"{{'xmin': {w}, 'xmax': {e}, 'ymin': 20, 'ymax': 26}} bbox")
    path = (tmp_path / "land.parquet").as_posix()
    db.execute(f"copy ({land('IN', 70, 78)} union all {land('XX', 78, 80)}) to '{path}'")
    own = m.own_cells(db, path, "IN", [68.0, 6.5, 97.5, 35.7])
    inside, border = b.tile_at(8, 23, 74), b.tile_at(8, 23, 78)
    assert list(inside) in own and list(border) not in own
