import gzip
import hashlib
import json
import pathlib
import sqlite3
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import build_places as b  # noqa: E402

DELHI = {"id": "india", "name": "India", "bbox": [68, 6.5, 97.5, 35.7]}


def row(name, category, lat, lon, conf=0.9, hierarchy=None, city="New Delhi", state="IN-DL", tel="+91 98 1111", web="https://www.x.in/?a=1", brand=None):
    return (name, category, hierarchy or ["x", category], conf, lat, lon, "Block A", city, state, tel, web, brand)


def poi(name, icon, lat, lon, ref=11):
    return {"name": name, "icon": icon, "label": "Cafe", "lat": lat, "lon": lon, "addr": "", "brand": "", "phone": None, "web": None, "ref": ref}


def make(tmp_path, overture, pois=(), areas=(), roads=()):
    db = tmp_path / "p.db"
    b.build(db, overture, (list(pois), list(areas), list(roads)), DELHI, 20261222, log=lambda *_: None)
    return sqlite3.connect(db)


def test_id_starts_with_the_map_tile(tmp_path):
    db = make(tmp_path, [row("Chaayos", "cafe", 28.6315, 77.2167)])
    (id_,) = db.execute("select id from place").fetchone()
    assert id_ >> b.SEQ_BITS == b.quadkey(28.6315, 77.2167)
    # Coarser tiles are prefixes: a range over ids is a range over the map.
    assert b.quadkey(28.6315, 77.2167, 10) == b.quadkey(28.6315, 77.2167) >> 12


def test_same_place_in_both_sources_becomes_one_with_the_best_of_each(tmp_path):
    db = make(tmp_path, [row("Khan Chacha", "restaurant", 28.6330, 77.2200)], [poi("Khan Chacha", "restaurant", 28.63411, 77.22091, 105)])
    rows = db.execute("select name, lat, phone, web, osm from place").fetchall()
    assert rows == [("Khan Chacha", 28634110, "+91981111", "x.in", 105)]  # OSM position, Overture phone


def test_misplaced_and_duplicate_entries_are_dropped(tmp_path):
    crowd = [row(f"Shop number {i}", "shopping", 28.6, 77.2) for i in range(b.CROWD)]
    db = make(tmp_path, [*crowd, row("India Gate", "monument", 28.6129, 77.2295), row("India Gate, New Delhi", "monument", 28.62, 77.23, conf=0.5),
                         row("KFC", "fast_food_restaurant", 28.6129, 77.2295), row("KFC", "fast_food_restaurant", 28.63, 77.22)])
    assert sorted(r[0] for r in db.execute("select name from place")) == ["India Gate", "KFC", "KFC"]


def test_search_finds_any_word_and_everyday_category_words(tmp_path):
    db = make(tmp_path, [row("Indian Oil", "gas_station", 28.6, 77.2), row("Indraprastha Apollo Hospital", "hospital", 28.54, 77.28)],
              areas=[("Hauz Khas", "suburb", 28.55, 77.2, 0, 21)], roads=[("MG Road", "primary", 28.5, 77.1, 900, 32), ("MG Road", "primary", 28.5001, 77.1, 100, 42)])

    def find(q):
        return [r[0] for r in db.execute("select p.name from search s join place p on p.id = s.rowid where search match ?", (q,))]

    assert find("apollo") == ["Indraprastha Apollo Hospital"]
    assert find("petrol pump") == ["Indian Oil"]
    assert find('"hau"*') == ["Hauz Khas"]
    assert find("mg road") == ["MG Road"]  # one entry per street, not one per piece


def test_other_names_find_a_place_and_the_short_name_is_shown(tmp_path):
    station = {**poi("Rajiv Chowk", "rail-metro", 28.6327, 77.2193, 31), "label": "Metro station", "alt": "राजीव चौक CP metro"}
    pizza = poi("Domino's Pizza", "restaurant", 28.60, 77.20, 41)
    db = make(tmp_path, [row("Rajiv Chowk, New Delhi", "train_station", 28.6328, 77.2194), row("Domino's Pizza | Soch, Regal Cinema, CP", "restaurant", 28.6, 77.2),
                         row("Indane Gas Service", "gas_station", 28.7, 77.3), row("Cashify Kiosk - Rajiv Chowk", "electronics_store", 28.6329, 77.2194)], [station, pizza])
    shown = {r[0]: r[1] for r in db.execute("select p.name, l.text from place p join label l on l.id = p.label")}
    assert shown["Rajiv Chowk"] == "Metro station"
    assert "Domino's Pizza" in shown
    assert shown["Indane Gas Service"] == "Gas agency"
    for q in (b.fold("राजीव चौक"), "cp metro", "rajiv chowk metro station"):
        assert db.execute("select p.name from search s join place p on p.id = s.rowid where search match ?", (q,)).fetchall()[0] == ("Rajiv Chowk",), q


def test_well_known_places_are_indexed_best_first(tmp_path):
    db = make(tmp_path, [row("Taj Tea Stall", "cafe", 28.6, 77.2, conf=0.5, web=None)], areas=[("Taj Ganj", "suburb", 27.16, 78.04, 0, 21), ("Taj City", "city", 27.1, 78.0, 900_000, 31),
                                                                                       ("Taj Ganj", "suburb", 27.161, 78.041, 0, 23)])
    found = db.execute("select p.name from (select rowid r from top where top match '\"taj\"*' order by rowid) t join prominent m on m.id = r join place p on p.id = m.place").fetchall()
    assert found == [("Taj City",), ("Taj Ganj",)]


def test_every_category_has_an_icon():
    for icon, weight in [*b.OVERTURE.values(), *b.GROUPS.values()]:
        assert icon in b.ICONS and 0 <= weight <= 60, icon
    assert set(b.WORDS) <= set(b.ICONS)


def test_package_and_catalog(tmp_path):
    db = tmp_path / "x.db"
    db.write_bytes(bytes(range(256)) * 200)
    area = b.package(DELHI, db, tmp_path / "out", 20261222, 5, part_size=300)
    joined = b"".join((tmp_path / "out" / p["file"]).read_bytes() for p in area["parts"])
    assert len(area["parts"]) > 1 and gzip.decompress(joined) == db.read_bytes()
    assert area["sha256"] == hashlib.sha256(db.read_bytes()).hexdigest()
    old = {"schema": 1, "areas": [{"id": "monaco"}, {"id": "india", "version": 1}]}
    assert [a["id"] for a in b.merge(old, area)["areas"]] == ["india", "monaco"]
    assert json.loads((tmp_path / "out" / "area.json").read_text(encoding="utf-8")) == area


def test_names_are_tidied():
    assert b.tidy_name("Red Fort - Lal Qila - लाल क़िला - لال قلعہ") == "Red Fort - Lal Qila"
    assert b.tidy_name("Dilli Haat | दिल्ली हाट") == "Dilli Haat"
    assert b.tidy_name("राजीव चौक") == "राजीव चौक"
    assert b.fold("Karim's Café") == "karims cafe"
    assert b.tidy_name("  SHARMA  SWEET HOUSE ") == "Sharma Sweet House"
    assert b.tidy_name("12345") is None and b.tidy_name("|") is None
    assert b.website("https://www.haldirams.com/?utm=1") == "haldirams.com"
