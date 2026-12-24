import gzip
import hashlib
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import build_region  # noqa: E402

R = {"id": "monaco", "name": "Monaco", "bbox": [7.4, 43.72, 7.44, 43.76]}


def test_package_splits_gzipped_tiles_into_verified_parts(tmp_path):
    tar = tmp_path / "tiles.tar"
    tar.write_bytes(bytes(range(256)) * 4000)
    area = build_region.package(R, tar, tmp_path / "out", 20261221, part_size=1000)
    assert area["version"] == 20261221 and area["valhalla"] == build_region.VALHALLA
    assert area["tarSize"] == tar.stat().st_size and area["tarSha256"] == hashlib.sha256(tar.read_bytes()).hexdigest()
    assert len(area["parts"]) > 1 and all(p["file"].startswith("routing-monaco-20261221.tar.gz.") for p in area["parts"])
    joined = b"".join((tmp_path / "out" / p["file"]).read_bytes() for p in area["parts"])
    for p in area["parts"]:
        data = (tmp_path / "out" / p["file"]).read_bytes()
        assert p["size"] == len(data) and p["sha256"] == hashlib.sha256(data).hexdigest()
    assert gzip.decompress(joined) == tar.read_bytes()  # what the phone does, part after part
    assert json.loads((tmp_path / "out" / "area.json").read_text()) == area


def test_merge_replaces_one_region_and_keeps_others():
    old = {"schema": 1, "areas": [{"id": "india", "version": 1}, {"id": "monaco", "version": 1}]}
    new = build_region.merge(old, {"id": "monaco", "version": 2})
    assert new == {"schema": 1, "areas": [{"id": "india", "version": 1}, {"id": "monaco", "version": 2}]}
    assert build_region.merge(None, {"id": "monaco"})["areas"] == [{"id": "monaco"}]


def test_engine_version_matches_the_app():
    kt = (build_region.ROOT / "core/routing/src/main/kotlin/io/github/jeelnadaa/waypoint/core/routing/RoutingAreas.kt").read_text()
    assert f'ENGINE_VALHALLA = "{build_region.VALHALLA}"' in kt


def test_real_speeds_are_used_where_they_are_true():
    regions = {r["id"]: r for r in json.loads(build_region.REGIONS.read_text())["regions"]}
    assert "--mjolnir-default-speeds-config /data/speeds.json" in build_region.config_command(regions["india"])
    assert "speeds" not in build_region.config_command(regions["monaco"])
    table = json.loads(build_region.SPEEDS.read_text())
    assert len(table) == 1 and "iso3166-1" not in table[0]  # India's roads carry no country in its extract
    for density in ("urban", "suburban", "rural"):
        assert [len(table[0][density][k]) for k in ("way", "link_exiting", "link_turning", "roundabout")] == [8, 5, 5, 8]


def test_regions_file_is_valid():
    regions = json.loads(build_region.REGIONS.read_text())["regions"]
    for r in regions:
        w, s, e, n = r["bbox"]
        assert w < e and s < n
        for lat, lon in r["test"]:
            assert w <= lon <= e and s <= lat <= n, r["id"]
