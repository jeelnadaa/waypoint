import gzip
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build_index as bi  # noqa: E402


def test_normalize_strips_accents_and_punctuation():
    assert bi.normalize("Café-de-la-Paix!") == "cafe de la paix"
    assert bi.normalize("  New   Delhi  ") == "new delhi"


def test_write_index_offsets_match_payload(tmp_path):
    idx = tmp_path / "places.wpsi"
    count = bi.write_index(idx, [
        ("New Delhi", "Delhi", "City", 28.6139, 77.2090, 2),
        ("Noida", "Uttar Pradesh", "City", 28.5355, 77.3910, 2),
        ("New Delhi Railway Station", "Delhi", "Station", 28.6429, 77.2195, 8),
        ("New Delhi", "Dup", "Town", 28.6139, 77.2090, 6),  # duplicate lower priority -> dropped
    ])
    assert count == 3
    raw = idx.read_bytes()
    lines = raw.decode("utf-8").splitlines()
    assert lines[0] == "WPSI1"
    offsets = {}
    for line in lines[1:]:
        if line == "---":
            break
        p, off, length = line.split("\t")
        offsets[p] = (int(off), int(length))
    assert "ne" in offsets and "no" in offsets
    ne_off, ne_len = offsets["ne"]
    ne_chunk = raw[ne_off:ne_off + ne_len].decode("utf-8")
    assert "New Delhi\tDelhi\tCity" in ne_chunk
    assert "Dup" not in ne_chunk
    assert "New Delhi Railway Station" in ne_chunk


def test_package_and_merge_catalog(tmp_path):
    idx = tmp_path / "places.wpsi"
    bi.write_index(idx, [("Monte Carlo", "Monaco", "Suburb", 43.7398, 7.4272, 10)])
    r = {"id": "monaco", "name": "Monaco", "bbox": [7.4, 43.7, 7.45, 43.8]}
    area = bi.package(r, idx, tmp_path / "out", 20261221)
    gz = tmp_path / "out" / area["file"]
    assert gzip.decompress(gz.read_bytes()) == idx.read_bytes()
    cat = bi.merge_catalog(None, area)
    assert cat["schema"] == 1 and [a["id"] for a in cat["areas"]] == ["monaco"]
    area2 = {**area, "version": 20261222}
    cat2 = bi.merge_catalog(cat, area2)
    assert len(cat2["areas"]) == 1 and cat2["areas"][0]["version"] == 20261222
    assert json.loads((tmp_path / "out" / "area.json").read_text())["id"] == "monaco"


def test_shops_amenities_and_buildings_are_indexed(tmp_path):
    assert {"cafe", "restaurant", "pharmacy", "atm", "clinic"}.issubset(bi.AMENITY_RANK.keys())
    assert {"office", "commercial", "mall", "apartments"}.issubset(bi.BUILDING_TYPES)
    idx = tmp_path / "places.wpsi"
    count = bi.write_index(idx, [
        ("Corner Bakery", "MG Road", "Bakery", 12.9716, 77.5946, 24),
        ("Orion Mall", "Rajajinagar", "Mall", 13.0110, 77.5549, 20),
        ("Apollo Clinic", "Indiranagar", "Clinic", 12.9784, 77.6408, 18),
    ])
    assert count == 3
    text = idx.read_bytes().decode("utf-8")
    assert "Corner Bakery\tMG Road\tBakery" in text
    assert "Orion Mall\tRajajinagar\tMall" in text
    assert "Apollo Clinic\tIndiranagar\tClinic" in text


def test_junk_names_dropped_and_nearby_distinct_shops_kept(tmp_path):
    idx = tmp_path / "places.wpsi"
    count = bi.write_index(idx, [
        ("yes", "MG Road", "Building", 12.9716, 77.5946, 26),
        ("building", "MG Road", "Building", 12.9717, 77.5947, 26),
        ("Chai Point", "Block A", "Cafe", 12.9716, 77.5946, 22),
        # ~110 m away: distinct branch must NOT be collapsed by the ~55 m dedup grid.
        ("Chai Point", "Block B", "Cafe", 12.9726, 77.5946, 22),
    ])
    assert count == 2
    text = idx.read_bytes().decode("utf-8")
    assert "Block A" in text and "Block B" in text
