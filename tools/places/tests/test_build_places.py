import gzip
import hashlib
import json
import pathlib
import sqlite3
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import build_places as b  # noqa: E402
import foursquare  # noqa: E402
import homes  # noqa: E402
import localities  # noqa: E402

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
    crowd += [row(f"Unsure shop {i}", "shopping", 28.7, 77.3, conf=0.2) for i in range(b.CROWD)] + [row("Ravi Electricals", "shopping", 28.7, 77.3)]
    db = make(tmp_path, [*crowd, row("India Gate", "monument", 28.6129, 77.2295), row("India Gate, New Delhi", "monument", 28.62, 77.23, conf=0.5),
                         row("KFC", "fast_food_restaurant", 28.6129, 77.2295), row("KFC", "fast_food_restaurant", 28.63, 77.22)])
    assert sorted(r[0] for r in db.execute("select name from place")) == ["India Gate", "KFC", "KFC", "Ravi Electricals"]  # unsure entries do not push out a good one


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


def test_addresses_name_areas_chowks_and_societies():
    got = set(localities.named_in("Shop 4, Anupam Plaza, near Yogi Chowk, opp. Swagat Soc, Palasia Main Rd, Palanpur Jakat Naka, Indore 452001", "indore"))
    assert got == {("building", "Anupam Plaza"), ("junction", "Yogi Chowk"), ("society", "Swagat Society"), ("street", "Palasia Main Road"), ("junction", "Palanpur Jakat Naka")}
    assert set(localities.named_in("B-12, 1st Floor, Sector-62, Noida")) == {("area", "Sector 62"), ("locality", "Noida")}
    assert list(localities.named_in("Ground Floor, Shop No 3, near petrol pump")) == []
    assert localities.canon("Palanpur Jakat Naka") == localities.canon("palanpur jakatnaka") and localities.canon("Yogi Chouk") == localities.canon("yogichowk")


def test_areas_nobody_mapped_come_from_the_addresses_around_them(tmp_path):
    def shop(i, addr, lat, lon):
        return (f"Shop {chr(65 + i)}x", "cafe", ["x", "cafe"], 0.9, lat, lon, addr, "Indore", "IN-MP", None, None, None)

    here = [shop(i, "12, near Vraj Chowk, Khajrana", 22.72 + i * 0.0002, 75.86) for i in range(14)]
    spread = [shop(i, "Ghost Chowk", 21.0 + i * 0.05, 72.5 + i * 0.05) for i in range(6)]  # nobody agrees where that is
    db = make(tmp_path, [*here, *spread], areas=[("Indore", "city", 22.7, 75.85, 4_500_000, 11)], roads=[("MG Road", "primary", 22.71, 75.88, 900, 32)])
    rows = {n: (l, a, lat, osm) for n, l, a, lat, osm in db.execute("select p.name, l.text, a.text, p.lat, p.osm from place p join label l on l.id = p.label left join area a on a.id = p.area")}
    assert rows["Vraj Chowk"][:2] == ("Junction", "Indore, Madhya Pradesh") and rows["Vraj Chowk"][3] is None
    assert abs(rows["Vraj Chowk"][2] - 22_721_400) < 400
    assert rows["Khajrana"][0] == "Locality" and "Ghost Chowk" not in rows
    assert rows["MG Road"][1] == "Indore, Madhya Pradesh"  # streets and areas can be searched with their city
    hits = [r[0] for r in db.execute("select p.name from search s join place p on p.id = s.rowid where search match 'cafe khajrana'")]
    assert len(hits) == 14


def test_every_kind_of_named_area_in_the_map_data_is_kept():
    def kind(name="X", node=True, **tags):
        return b.area_kind({k.replace("__", ":"): v for k, v in tags.items()}, name, node)

    assert kind(junction="yes") == "junction" and kind("Ravi Nagar Chowk", highway="traffic_signals") == "junction"
    assert kind("Muktanand Society", node=False, landuse="residential") == "society" and kind("ONGC Colony", node=False, landuse="residential") == "locality"
    assert kind(node=False, building="apartments") == "society" and kind("Gurjar Chowk") == "junction" and kind("Vishal Colony") == "locality"
    assert kind(place="suburb") == "suburb" and kind(boundary="administrative", admin_level="5") == "district"
    assert kind("Sharma Ji") is None and kind(highway="bus_stop") is None and kind("Fence Society", barrier="wall") is None


def test_the_town_of_a_spot_depends_on_the_size_of_the_town():
    near = b.Nearest([("Delhi", 28.65, 77.23, b.city_reach("city", 11_000_000)), ("Noida", 28.57, 77.33, b.city_reach("city", 640_000))], 60_000)
    assert near(28.58, 77.34) == "Noida" and near(28.62, 77.21) == "Delhi" and near(20.0, 70.0) is None


def test_societies_filed_as_something_else_are_societies():
    kind = lambda name, category, contact=False: homes.kind_of(name, category, contact)  # noqa: E731
    assert kind("Swagat Society", "historic_site") == ("society", "Swagat Society")
    assert kind("Pooja Apartments Gate 2", "historic_site") == ("society", "Pooja Apartments")
    assert kind("275 Vibhusha Bunglows", "lodging") == ("society", "Vibhusha Bunglows")
    assert kind("Milan Park Cooperative Housing Society Ltd", "real_estate_service") == ("society", "Milan Park Cooperative Housing Society")
    assert kind("Tirupati Township Part-1", "lodging") == ("society", "Tirupati Township Part-1")
    assert kind("Prestige Tower - A Block Gate", "historic_site") == ("building", "Prestige Tower")
    assert kind("Patrakar Chauraha", "historic_site") == ("junction", "Patrakar Chauraha")
    assert kind("Kaladeep", "apartment") == ("society", "Kaladeep")
    # Hotels, hostels, estate agents and real sights stay what they are.
    for name, category in (("Hotel Swagat Residency", "hotel"), ("OYO 3649 Hotel Balaji Residency", "lodging"), ("Gokul Residency Boys Hostel", "lodging"), ("Parth Residency", "hotel"),
                           ("Shree Sai Property Dealers", "real_estate_service"), ("Raj Apartment Rentals", "real_estate_service"), ("Rajwada Fort", "historic_site"), ("Teen Darwaza", "historic_site"),
                           ("Swagat Society Medical Store", "pharmacy"), ("Law Garden", "park"), ("Home", "historic_site"), ("Rajendra Singh Home", "historic_site")):
        assert kind(name, category) is None, name
    assert kind("Omkar Residency", "lodging", contact=True) is None and kind("Omkar Residency", "lodging") == ("society", "Omkar Residency")
    assert kind("L 9 Akanksha Apartment, Sola Road, Ghatlodiya", "historic_site") == ("society", "Akanksha Apartment")
    assert not homes.is_sight("Lodhi Road") and homes.is_address("8/93,Aadarsh nagar road") and homes.is_address("Z-25") and not homes.is_address("Hotel 7 Seas")
    assert homes.is_sight("Teen Darwaza") and homes.is_sight("Hutheesing Jain Temple") and not homes.is_sight("Riviera Blues")


def test_societies_are_on_the_map_once_even_when_the_source_is_unsure(tmp_path):
    bare = dict(tel=None, web=None)
    fsq = [("Kaladeep", "apartment", 23.05, 72.55, "Navrangpura", "Ahmedabad"), ("Swagat Society", "apartment", 23.0305, 72.5505, "", "Ahmedabad"), ("A Shop", None, 23.06, 72.56, "Near Milan Park Society", "Ahmedabad"),
           ("B Shop", None, 23.0603, 72.5603, "Opp. Milan Park Society", "Ahmedabad")]
    db = tmp_path / "p.db"
    b.build(db, [row("Swagat Society", "historic_site", 23.03, 72.55, conf=0.15, **bare), row("swagat society gate 1", "lodging", 23.0301, 72.5502, conf=0.6, **bare), row("Riviera Blues", "historic_site", 23.04, 72.55, **bare),
                 row("Home", "historic_site", 23.041, 72.55, **bare), row("Rajwada Fort", "historic_site", 23.042, 72.55), row("Unsure Cafe", "cafe", 23.043, 72.55, conf=0.2)],
            ([], [("Vrundavan Society", "society", 23.01, 72.5, 0, 0)], []), DELHI, 20261222, log=lambda *_: None, foursquare=fsq)
    found = sqlite3.connect(db).execute("select p.name, l.text from place p join label l on l.id = p.label order by 1").fetchall()
    assert found == [("Kaladeep", "Housing society"), ("Milan Park Society", "Housing society"), ("Rajwada Fort", "Historic site"), ("Riviera Blues", "Building"), ("Swagat Society", "Housing society"), ("Unsure Cafe", "Cafe"), ("Vrundavan Society", "Housing society")]


def test_unsure_places_are_kept_but_come_last(tmp_path):
    db = make(tmp_path, [row("Blue Tokai Coffee", "cafe", 28.6, 77.2), row("Blue Tokai Coffee", "cafe", 28.604, 77.203, conf=0.2), row("Blue Tokai", "cafe", 28.6004, 77.2, conf=0.2),
                         row("Sharma General Store", "shopping", 28.61, 77.21, conf=0.12), row("Grand Fort View", "monument", 28.7, 77.3, conf=0.12)])
    rank = dict(db.execute("select name, rank from place").fetchall())
    assert set(rank) == {"Blue Tokai Coffee", "Sharma General Store", "Grand Fort View"}  # a second page of a known shop adds nothing
    assert rank["Sharma General Store"] < rank["Blue Tokai Coffee"] and rank["Grand Fort View"] <= 24


def test_foursquare_fills_the_gaps_and_leaves_out_what_is_old_or_no_place(tmp_path):
    assert foursquare.category("[Retail > Hardware Store]", "2021-01-01") == "hardware_home_and_garden_store"
    assert foursquare.category("[Retail > Hardware Store]", "2013-01-01") is None  # shops close
    assert foursquare.category("[Community and Government > Spiritual Center > Hindu Temple]", "2011-01-01") == "hindu_place_of_worship"
    assert foursquare.category("[Community and Government > Residential Building > Apartment or Condo]", "2012-01-01") == "apartment"
    assert foursquare.category("['Dining and Drinking > Cafe, Coffee, and Tea House > Café']", "2020-01-01") == "cafe"
    for path in ("[Travel and Transportation > Road]", "[Landmarks and Outdoors > States and Municipalities > City]", "[Travel and Transportation > Transport Hub > Airport > Plane]", "", None):
        assert foursquare.category(path, "2024-01-01") is None, path
    unknown = [c for _, c, _ in foursquare.RULES if c and c not in b.OVERTURE and c not in b.GROUPS and c not in homes.CATEGORIES]
    assert not unknown
    db = tmp_path / "p.db"
    b.build(db, [row("Haldiram's", "restaurant", 28.6, 77.2)], ([], [], []), DELHI, 20261222, log=lambda *_: None,
            foursquare=[("Haldiram's", "restaurant", 28.601, 77.201, "", "Delhi", "Restaurant", None, None), ("Gupta Hardware", "hardware_home_and_garden_store", 28.62, 77.22, "Main Bazar", "Delhi", "Hardware Store", "+91 98", None),
                        ("1", "cafe", 28.64, 77.24, "", "Delhi", "Café", None, None), ("Old Shop", None, 28.63, 77.23, "", "Delhi", "Retail", None, None)])
    assert sqlite3.connect(db).execute("select p.name, l.text from place p join label l on l.id = p.label order by 1").fetchall() == [("Gupta Hardware", "Hardware store"), ("Haldiram's", "Restaurant")]


def test_things_without_a_name_are_called_what_they_are(tmp_path):
    assert b.nameless({"amenity": "fuel", "brand": "Indian Oil"}) == "Indian Oil"
    assert b.nameless({"amenity": "atm", "operator": "State Bank of India"}) == "State Bank of India ATM"
    assert b.nameless({"amenity": "toilets"}) == "Toilets"
    assert b.nameless({"amenity": "parking", "access": "private"}) is None and b.nameless({"amenity": "bench"}) is None
    pump = {**poi("Petrol pump", "fuel", 28.6, 77.2, 11), "label": "Gas station", "nameless": True}
    db = make(tmp_path, [], [pump, {**pump, "lat": 28.6005, "ref": 21}, {**pump, "lat": 28.61, "ref": 31}, {**poi("Indian Oil", "fuel", 28.6101, 77.2, 41), "label": "Gas station"}])
    assert sorted(db.execute("select name, osm from place").fetchall()) == [("Indian Oil", 41), ("Petrol pump", 11)]


def test_businesses_on_a_made_up_spot_go_where_their_address_says(tmp_path):
    crowd = [row(f"Shop number {i}", "shopping", 28.6, 77.2)[:6] + ("Nowhere", "New Delhi", "IN-DL", None, None, None) for i in range(b.CROWD)]
    lost = row("Kiran Tailors", "shopping", 28.6, 77.2)[:6] + ("Shop 4, Anupam Plaza, Hauz Khas", "New Delhi", "IN-DL", None, None, None)
    db = make(tmp_path, [*crowd, lost], areas=[("Anupam Plaza", "building", 28.55, 77.2, 0, 21)])
    assert db.execute("select lat, lon from place where name = 'Kiran Tailors'").fetchall() == [(28550000, 77200000)]
    assert db.execute("select count(*) from place where name like 'Shop number%'").fetchone() == (0,)


def test_pin_codes_can_be_searched_but_are_not_drawn(tmp_path):
    db = make(tmp_path, [(*row(f"Shop {i} Traders", "shopping", 28.55 + i / 1000, 77.2), "110 016") for i in range(5)] + [(*row("Lone Traders", "shopping", 28.7, 77.1), "110099")])
    assert db.execute("select p.name, p.osm from search s join place p on p.id = s.rowid where search match '110016'").fetchall() == [("110016", 0)]
    assert db.execute("select count(*) from place where name = '110099'").fetchone() == (0,)
