"""Builds a region's offline places database (SPEC.md §7.3).

    python tools/places/build_places.py india --work work --out dist

Sources: Overture Maps places (CDLA-Permissive-2.0 / Apache-2.0 / CC0: Meta, Microsoft, Foursquare, ...), and
OpenStreetMap (ODbL) for towns, localities, streets and precisely placed POIs. A place known to both keeps the
OpenStreetMap position and the Overture phone/website. Areas, chowks and societies that OpenStreetMap lacks are worked
out from the addresses of the businesses around them (localities.py). Every row knows its locality, city and state.

The file is SQLite. A place's id starts with the quadkey of its zoom-16 tile, so "what is in this part of the map" and
"nearest first" searches are plain id ranges and need no extra index:

    id = (quadkey16 << 20) | sequence
    place(id, name, icon, label, rank, lat, lon, addr, area, phone, web, osm)     lat/lon in 1e-6 degrees
    label(id, text)   "Indian restaurant"        area(id, text)   "Noida, Uttar Pradesh"
    search            FTS5 over name + other names, brand, category words and area; rowid = place.id
    top, prominent    the same index over well-known places only, best first: prominent(id, place), top.rowid = prominent.id
    meta(key, value)  schema, region, version, icons (JSON list: index = place.icon), counts, attribution
"""
from __future__ import annotations

import argparse
import datetime
import gzip
import hashlib
import json
import math
import os
import pathlib
import re
import shutil
import sqlite3
import sys
import unicodedata
import urllib.request
from collections import defaultdict

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools" / "themegen"))
import categories as cat  # noqa: E402

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import foursquare as fsq  # noqa: E402
import homes  # noqa: E402
import localities  # noqa: E402

REGIONS = ROOT / "tools" / "routing" / "regions.json"
SCHEMA = 1
TILE_ZOOM = 16
SEQ_BITS = 20
MIN_CONFIDENCE = 0.35  # from here on an entry stands for itself
LOW_CONFIDENCE = 0.1  # below that a business comes last, and only when nothing of its name is near
CROWD = 14  # this many places on one exact point: a made-up position
PART_SIZE = 1_900_000_000
S3 = "overturemaps-us-west-2"

# Icons that are not map badges: search shows them, the map already draws them.
AREA_ICONS = ["city", "town", "village", "locality", "road", "junction"]
ICONS = cat.all_icons() + AREA_ICONS

# Overture basic_category -> (icon, importance 0..60). Unlisted ones fall back to their top-level group.
OVERTURE = {
    "restaurant": ("restaurant", 26), "casual_eatery": ("restaurant", 22), "fast_food_restaurant": ("fast-food", 26), "food_truck_stand": ("fast-food", 14),
    "cafe": ("cafe", 27), "coffee_shop": ("cafe", 27), "bar": ("bar", 25), "lounge": ("bar", 22), "non_alcoholic_beverage_venue": ("cafe", 18), "smoothie_juice_bar": ("cafe", 18),
    "food_and_beverage_store": ("grocery", 20), "bakery": ("bakery", 24), "convenience_store": ("convenience", 18), "warehouse_club_store": ("grocery", 26),
    "fashion_and_apparel_store": ("clothing-store", 18), "electronics_store": ("mobile-phone", 18), "hardware_home_and_garden_store": ("hardware", 13), "shopping": ("shop", 14),
    "pharmacy_and_drug_store": ("pharmacy", 26), "auto_dealer": ("car", 17), "vehicle_dealer": ("car", 15), "vehicle_parts_store": ("car", 10), "flowers_and_gifts_store": ("gift", 14),
    "shopping_mall": ("shopping-mall", 46), "department_store": ("shopping-mall", 36), "books_music_and_video_store": ("library", 16), "sporting_goods_store": ("shop", 14),
    "personal_care_and_beauty_store": ("beauty-salon", 14), "toys_and_games_store": ("gift", 14), "animal_and_pet_store": ("veterinary", 13),
    "hotel": ("lodging", 28), "resort": ("lodging", 26), "lodging": ("lodging", 20), "private_lodging": ("lodging", 10), "bed_and_breakfast": ("lodging", 14),
    "hospital": ("hospital", 38), "dental_clinic": ("dentist", 17), "vision_or_eye_care_clinic": ("optician", 17), "health_care": ("doctor", 16), "surgery": ("doctor", 17),
    "bank_or_credit_union": ("bank", 25), "atm": ("atm", 20), "gas_station": ("fuel", 36), "electric_vehicle_charging_station": ("charging-station", 30), "parking": ("parking", 24),
    "automotive_service": ("car-repair", 13), "taxi_or_ride_share_service": ("taxi", 12), "train_station": ("rail", 52), "airport": ("airport", 58),
    "public_transit_facility_or_service": ("bus", 26), "college_university": ("college", 34), "elementary_school": ("school", 22), "high_school": ("school", 24),
    "middle_school": ("school", 22), "preschool": ("school", 13), "place_of_learning": ("school", 18), "library": ("library", 26), "campus_building": ("college", 14),
    "hindu_place_of_worship": ("hinduism", 28), "muslim_place_of_worship": ("religious-muslim", 28), "christian_place_of_worship": ("religious-christian", 27),
    "sikh_place_of_worship": ("sikhism", 30), "buddhist_place_of_worship": ("religious-buddhist", 29), "place_of_worship": ("place-of-worship", 24), "religious_organization": ("place-of-worship", 14),
    "historic_site": ("historic", 30), "monument": ("monument", 42), "museum": ("museum", 42), "art_gallery": ("art-gallery", 20), "movie_theater": ("cinema", 34),
    "performing_arts_venue": ("theatre", 28), "stadium_arena": ("stadium", 38), "music_venue": ("music", 20), "dance_club": ("music", 22), "amusement_park": ("amusement-park", 42),
    "zoo": ("zoo", 46), "park": ("park", 34), "gym": ("gym", 18), "fitness_studio": ("gym", 15), "sport_or_fitness_facility": ("gym", 14), "event_venue": ("star", 14),
    "police_station": ("police", 34), "fire_station": ("fire-station", 30), "embassy": ("embassy", 32), "government_office": ("town-hall", 24), "post_office": ("post", 26),
    "personal_or_beauty_service": ("beauty-salon", 13), "laundry_service": ("laundry", 13), "travel_service": ("suitcase", 10), "manufacturer": ("industry", 6),
}
GROUPS = {
    "food_and_drink": ("restaurant", 18), "shopping": ("shop", 12), "health_care": ("doctor", 14), "education": ("school", 12), "lodging": ("lodging", 16),
    "sports_and_recreation": ("pitch", 14), "arts_and_entertainment": ("star", 12), "cultural_and_historic": ("attraction", 22), "travel_and_transportation": ("suitcase", 9),
    "community_and_government": ("town-hall", 14), "lifestyle_services": ("beauty-salon", 9), "services_and_business": ("briefcase", 6), "geographic_entities": ("viewpoint", 20),
}
# Words people type that never appear in a shop's name.
WORDS = {
    "fuel": "petrol pump gas station diesel cng fuel", "charging-station": "ev charging station electric", "atm": "atm cash", "bank": "bank", "pharmacy": "medical store chemist pharmacy medicine",
    "hospital": "hospital emergency", "doctor": "clinic doctor", "dentist": "dentist dental clinic", "restaurant": "restaurant food dining", "fast-food": "fast food", "cafe": "cafe coffee tea chai",
    "bar": "bar pub", "lodging": "hotel stay guest house", "grocery": "grocery kirana supermarket", "shopping-mall": "mall shopping", "parking": "parking", "rail": "railway station train",
    "rail-metro": "metro station", "bus": "bus stop stand", "airport": "airport", "park": "park garden", "gym": "gym fitness", "beauty-salon": "salon parlour spa haircut", "cinema": "cinema movie theatre multiplex",
    "car-repair": "car service mechanic garage puncture", "school": "school", "college": "college university", "police": "police station", "post": "post office", "hinduism": "temple mandir",
    "religious-muslim": "mosque masjid", "sikhism": "gurudwara gurdwara", "religious-christian": "church", "mobile-phone": "mobile phone electronics store", "clothing-store": "clothes garments fashion",
    "toilet": "toilet washroom restroom", "junction": "chowk circle crossing junction chauraha char rasta square", "building": "society apartment building residency",
}
PLACE_KINDS = {"city": ("city", 100), "town": ("town", 88), "suburb": ("locality", 74), "quarter": ("locality", 66), "village": ("village", 62),
               "neighbourhood": ("locality", 60), "hamlet": ("village", 48), "locality": ("locality", 44), "borough": ("locality", 66),
               # Not place=* values: what read_osm and localities.py make of other tags and of addresses.
               "district": ("locality", 62), "subdistrict": ("locality", 50), "block": ("locality", 42), "junction": ("junction", 44), "society": ("building", 32), "building": ("building", 22)}
KIND_LABEL = {"suburb": "Locality", "quarter": "Locality", "neighbourhood": "Locality", "borough": "Locality", "block": "Locality", "hamlet": "Village", "subdistrict": "Taluka", "society": "Housing society"}
JUNCTION_NAME = re.compile(r"\b(?:chowk|chouk|chok|chauraha|circle|char ?rasta|junction|crossing|tiraha|naka)\b|चौक|चौराहा|ચોક|સર્કલ|ચાર રસ્તા", re.I)
AREA_NAME = re.compile(r"\b(?:nagar|colony|vihar|enclave|society|soc|residency|apartments?|township|sector|block|pocket|phase|layout|gam|gaon|wadi|puram|mohalla|gali|bagh|park|heights|bungalows|market)\b|नगर|कॉलोनी|नगर|નગર|સોસાયટી", re.I)
SOCIETY_NAME = re.compile(r"\b(?:society|soc|residency|apartments?|appartments?|heights|towers?|bungalows|bunglows|row houses?|villas?|chs|chsl|enclave|flats|greens|homes|township)\b", re.I)
ROADS = {"motorway": 46, "trunk": 45, "primary": 42, "secondary": 38, "tertiary": 33, "residential": 24, "unclassified": 24, "living_street": 22, "pedestrian": 24}


# Vowel signs belong to words: without them Hindi names fall apart into single letters.
TOKENIZER = "unicode61 remove_diacritics 2 categories 'L* N* Co Mc Mn'"
TRANSIT = {"rail", "rail-metro", "bus", "airport"}
PROMINENT = 58  # rank from which a place can be found from anywhere in the country
LPG = re.compile(r"\b(?:indane|bharat ?gas|hp gas|gas (?:service|agency|agencies|gramin|distribut)\w*)\b", re.I)


# --- Helpers -------------------------------------------------------------------------------------------------------

def quadkey(lat: float, lon: float, zoom: int = TILE_ZOOM) -> int:
    n = 1 << zoom
    x = min(n - 1, max(0, int((lon + 180) / 360 * n)))
    s = math.sin(math.radians(max(-85.05, min(85.05, lat))))
    y = min(n - 1, max(0, int((0.5 - math.log((1 + s) / (1 - s)) / (4 * math.pi)) * n)))
    q = 0
    for i in range(zoom):
        q |= ((x >> i) & 1) << (2 * i) | ((y >> i) & 1) << (2 * i + 1)
    return q


def norm(s: str) -> str:
    s = "".join(c for c in unicodedata.normalize("NFKD", s.lower()) if not unicodedata.combining(c))
    return re.sub(r"[^\w]+", " ", s).strip()


def fold(s: str) -> str:
    """Text as it goes into the search index. PlacesDb.normalize does the same to what the user types."""
    s = re.sub(r"(?<=\w)['’`](?=s\b)", "", unicodedata.normalize("NFKD", s.lower()))
    return "".join(c for c in s if unicodedata.category(c) != "Mn")


def pretty(category: str | None) -> str:
    return (category or "").replace("_", " ").strip().capitalize()


def meters(a_lat, a_lon, b_lat, b_lon) -> float:
    return math.hypot((a_lat - b_lat) * 111_195, (a_lon - b_lon) * 111_195 * math.cos(math.radians(a_lat)))


def city_reach(kind: str, population: int) -> float:
    """How far a city's name is used around its centre, in metres: Delhi about 50 km, a small town 6."""
    return (8_000 if kind == "city" else 4_000) + math.sqrt(population) * 12.5


class Nearest:
    """The named spot a position belongs to: the smallest distance relative to the spot's own reach."""

    def __init__(self, spots, far: float, limit: float = 4.0):
        self.cell = far / 111_195
        self.far, self.limit = far, limit
        self.grid: dict = defaultdict(list)
        self.memo: dict = {}
        for name, lat, lon, reach in spots:
            self.grid[(math.floor(lat / self.cell), math.floor(lon / self.cell))].append((name, lat, lon, reach))

    def __call__(self, lat: float, lon: float) -> str | None:
        fine = min(0.01, self.cell / 12)
        key = (round(lat / fine), round(lon / fine))
        if key not in self.memo:
            y, x = math.floor(lat / self.cell), math.floor(lon / self.cell)
            best, best_d = None, self.limit
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    for name, a, o, reach in self.grid.get((y + dy, x + dx), ()):
                        d = meters(key[0] * fine, key[1] * fine, a, o)
                        if d < self.far and d / reach < best_d:
                            best, best_d = name, d / reach
            self.memo[key] = best
        return self.memo[key]


def is_landmark(icon: str) -> bool:
    return icon == "shopping-mall" or icon in cat.ICONS and cat.family(icon) in ("culture", "outdoor", "transit")


def landmark_key(n: str) -> str:
    """"Select City Walk Mall, Saket, New Delhi" and "Select Citywalk" are one place."""
    n = re.sub(r"(?: new)?(?: delhi| india| mumbai| bengaluru| bangalore| kolkata| chennai| hyderabad| pune| gurgaon| gurugram| noida)+$", "", n) or n
    return re.sub(r" (?:shopping )?(?:mall|metro station|railway station|station)\b.*$", "", n).replace(" ", "")


def phone(p: str | None) -> str | None:
    return re.sub(r"[^\d+]", "", p) or None if p else None


def website(w: str | None) -> str | None:
    if not w:
        return None
    w = re.sub(r"^https?://(www\.)?", "", w.strip()).split("?")[0].rstrip("/")
    return w if 3 < len(w) <= 120 and "." in w else None


def other_names(tags, name: str) -> str:
    """What else people call it: "CP", "AIIMS", "राजीव चौक". Searched, never shown."""
    found = []
    for key in ("name", "name:en", "name:hi", "alt_name", "alt_name:en", "short_name", "short_name:en", "old_name", "old_name:en", "loc_name", "official_name:en"):
        for x in (tags.get(key) or "").split(";"):
            x = x.strip()
            if x and x != name and x not in found:
                found.append(x)
    return " ".join(found)[:200]


def tidy_name(name: str) -> str | None:
    name = re.sub(r"[\s_]+", " ", name).strip(" -|,.")
    if len(name) > 5 and max(map(len, name.split(" ")), default=0) == 1:
        return None  # "u m a n g"
    if not 2 <= len(name) <= 90 or not re.search(r"\w", name) or re.fullmatch(r"[\d\W]+", name):
        return None
    if re.match(r"[A-Za-z]{3}", name):  # "Dilli Haat | दिल्ली हाट": the same name again in another script
        while m := re.search(r"\s*[-|/,(]\s*([^A-Za-z0-9|/,(]+)$", name):
            if not re.search(r"[^\W\d_]", m.group(1)):
                break
            name = name[:m.start()]
    if name.isupper() and len(name) > 5 and " " in name:
        name = " ".join(w if len(w) <= 3 else w.capitalize() for w in name.split(" "))
    return name


# --- OpenStreetMap ---------------------------------------------------------------------------------------------------

# Things people look for whatever their name is: "petrol pump", "toilet", "ATM". (what it is called, how near another one of the kind may be)
NAMELESS = {"fuel": ("Petrol pump", 120), "charging-station": ("EV charging station", 60), "atm": ("ATM", 25), "toilet": ("Toilets", 40), "drinking-water": ("Drinking water", 40), "parking": ("Parking", 60),
            "hospital": ("Hospital", 250), "doctor": ("Clinic", 80), "pharmacy": ("Medical store", 60), "police": ("Police", 200), "fire-station": ("Fire station", 300), "post": ("Post office", 200), "bank": ("Bank", 60),
            "school": ("School", 250), "hinduism": ("Temple", 80), "religious-muslim": ("Mosque", 80), "religious-christian": ("Church", 80), "sikhism": ("Gurudwara", 80), "religious-buddhist": ("Buddhist temple", 80),
            "place-of-worship": ("Place of worship", 80)}


def nameless(tags) -> str | None:
    """What to call an object without a name: its brand or operator, or what it is."""
    hit = osm_icon(tags)
    if not hit or hit[0] not in NAMELESS or tags.get("access") in ("private", "no") or "yes" in (tags.get("disused"), tags.get("abandoned")):
        return None
    whose = tidy_name(tags.get("brand") or tags.get("operator") or "") if hit[0] in ("fuel", "charging-station", "atm", "bank", "pharmacy", "hospital") else None
    what = NAMELESS[hit[0]][0]
    return f"{whose} {what}" if whose and hit[0] in ("atm", "charging-station") and what.lower() not in whose.lower() else whose or what


def osm_icon(tags) -> tuple[str, str] | None:
    """(icon, label) of an OSM object, using the same table as the map style."""
    by_value = {}
    for icon, d in cat.ICONS.items():
        for v in d["c"]:
            by_value.setdefault(v, icon)
    osm_icon.table = getattr(osm_icon, "table", None) or {**by_value, **{v: i for i, d in cat.ICONS.items() for v in d.get("sub", [])}}
    t = osm_icon.table
    if tags.get("amenity") == "place_of_worship":
        return t.get(tags.get("religion", ""), "place-of-worship"), pretty(tags.get("religion")) + " place of worship" if tags.get("religion") else "Place of worship"
    if tags.get("railway") in ("station", "halt"):
        metro = tags.get("station") in ("subway", "light_rail", "monorail") or tags.get("subway") == "yes"
        return ("rail-metro", "Metro station") if metro else ("rail", "Railway station")
    if tags.get("aeroway") == "aerodrome":
        return "airport", "Airport"
    for key in ("amenity", "shop", "tourism", "leisure", "historic", "healthcare", "office", "craft"):
        v = tags.get(key)
        if not v or v in cat.HIDDEN_CLASSES or v == "no":
            continue
        icon = t.get(v) or {"shop": "shop", "tourism": "attraction", "historic": "historic", "healthcare": "doctor", "office": "briefcase", "craft": "briefcase",
                            }.get(key) or {"hotel": "lodging", "guest_house": "lodging", "hostel": "lodging", "clinic": "doctor", "community_centre": "town-hall"}.get(v)
        if v in ("hotel", "guest_house", "hostel", "motel", "apartment"):
            icon = "lodging"
        if icon:
            return icon, pretty(v if v != "yes" else key)
    return None


def area_kind(tags, name: str, node: bool) -> str | None:
    """The PLACE_KINDS key of anything that is a part of town rather than a business: areas, chowks, societies, buildings."""
    place = tags.get("place")
    if place in PLACE_KINDS and place not in ("district", "subdistrict", "block", "junction", "society", "building"):
        return place
    if place == "square":
        return "junction"
    if tags.get("boundary") == "administrative":
        level = tags.get("admin_level", "")
        return {"5": "district", "6": "subdistrict"}.get(level) or ("locality" if level.isdigit() and int(level) >= 8 else None)
    if tags.get("junction") in ("yes", "roundabout", "circular") or (node and tags.get("highway") in ("traffic_signals", "crossing", "motorway_junction", "mini_roundabout", "turning_circle") and JUNCTION_NAME.search(name)):
        return "junction"
    if any(k in tags for k in ("highway", "railway", "public_transport", "barrier", "route", "waterway")):
        return None
    if osm_icon(tags):
        return None
    use = tags.get("landuse")
    if use == "residential":
        return "society" if SOCIETY_NAME.search(name) or tags.get("residential") == "apartments" else "locality"
    if use in ("commercial", "retail", "industrial"):
        return "locality" if AREA_NAME.search(name) or use == "industrial" else "building"
    if place:
        return "block"  # city_block, plot, and the values people make up
    if "building" in tags:
        return "society" if tags["building"] in ("apartments", "residential") or SOCIETY_NAME.search(name) else "building"
    # A bare name on a point: only when the name itself says what it is.
    if any(k in tags for k in ("amenity", "shop", "office", "craft", "man_made", "power", "natural", "tourism", "leisure", "historic", "healthcare")):
        return None
    if JUNCTION_NAME.search(name):
        return "junction"
    if SOCIETY_NAME.search(name):
        return "society"
    return "locality" if AREA_NAME.search(name) else None


def read_osm(pbf: pathlib.Path, index: str) -> tuple[list, list, list]:
    """(pois, areas, roads) from an OSM extract."""
    import osmium

    pois, areas, roads = [], [], []
    keys = ("amenity", "shop", "tourism", "leisure", "historic", "healthcare", "office", "craft", "railway", "aeroway", "place", "highway",
            "junction", "landuse", "building", "boundary", "public_transport", "name")
    # Areas, because the largest places (campuses, malls, forts, whole neighbourhoods) are often relations.
    fp = (osmium.FileProcessor(str(pbf), osmium.osm.NODE | osmium.osm.WAY | osmium.osm.AREA).with_locations(index)
          .with_areas(osmium.filter.KeyFilter("name"), osmium.filter.KeyFilter(*keys))
          .with_filter(osmium.filter.KeyFilter("name", "amenity")).with_filter(osmium.filter.KeyFilter(*keys)))
    for o in fp:
        tags = o.tags
        name = tidy_name(tags.get("name:en") or tags.get("name") or "")
        called = name is not None
        name = name or (nameless(tags) if "amenity" in tags else None)
        if not name or "route" in tags:
            continue
        kind = None
        if o.is_node():
            lat, lon, ref = o.location.lat, o.location.lon, o.id * 10 + 1
        elif o.is_area():
            if o.from_way() or "highway" in tags:
                continue
            ring = [(n.location.lat, n.location.lon) for r in o.outer_rings() for n in r if n.location.valid()]
            if not ring:
                continue
            lat, lon, ref = (min(p[0] for p in ring) + max(p[0] for p in ring)) / 2, (min(p[1] for p in ring) + max(p[1] for p in ring)) / 2, o.orig_id() * 10 + 3
        else:
            pts = [(n.location.lat, n.location.lon) for n in o.nodes if n.location.valid()]
            if not pts:
                continue
            if tags.get("junction") in ("roundabout", "circular") and JUNCTION_NAME.search(name):
                pass  # "Rajiv Circle" is a place, not a street
            elif "highway" in tags and len(pts) >= 2:
                if tags["highway"] in ROADS:
                    mid = pts[len(pts) // 2]
                    size = meters(*pts[0], *pts[-1])
                    roads.append((name, tags["highway"], mid[0], mid[1], size, o.id * 10 + 2))
                continue
            lat, lon, ref = sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts), o.id * 10 + 2
        kind = area_kind(tags, name, o.is_node()) if called else None
        if kind:
            areas.append((name, kind, lat, lon, int(re.sub(r"\D", "", tags.get("population", "")) or 0), ref, other_names(tags, name)))
            continue
        hit = osm_icon(tags)
        if not hit and (tags.get("highway") == "bus_stop" or (tags.get("public_transport") in ("platform", "station") and tags.get("train") != "yes" and "railway" not in tags)):
            hit = ("bus", "Bus stop")
        if not hit and tags.get("amenity") and tags["amenity"] not in cat.HIDDEN_CLASSES:
            hit = ("briefcase", pretty(tags["amenity"]))
        if hit and hit[0] in ("rail", "rail-metro") and (tags.get("construction") == "yes" or tags.get("opening_date", "")[:4] >= str(datetime.date.today().year)):
            hit = (hit[0], "Station under construction")
        if hit:
            addr = ", ".join(x for x in (" ".join(y for y in (tags.get("addr:housenumber"), tags.get("addr:street")) if y), tags.get("addr:suburb")) if x)
            pois.append({"name": name, "icon": hit[0], "label": hit[1], "lat": lat, "lon": lon, "addr": addr, "brand": tags.get("brand", ""),
                         "phone": phone(tags.get("phone") or tags.get("contact:phone")), "web": website(tags.get("website") or tags.get("contact:website")), "ref": ref, "alt": other_names(tags, name), "nameless": not called})
    return pois, areas, roads


# --- Overture --------------------------------------------------------------------------------------------------------

def latest_release() -> str:
    with urllib.request.urlopen(f"https://{S3}.s3.amazonaws.com/?list-type=2&prefix=release/&delimiter=/", timeout=60) as r:
        return sorted(re.findall(r"<Prefix>release/([\d\-.]+)/</Prefix>", r.read().decode()))[-1]


FOURSQUARE_CONFIDENCE = 0.09  # after everything Overture has
FOURSQUARE = "s3://us-west-2.opendata.source.coop/fused/fsq-os-places/2025-02-06/places/*.parquet"


def read_foursquare(source: str, bbox: list[float], country: str | None, remote: bool):
    """Foursquare's open places (Apache-2.0, the last release anyone can read without an account):
    (name, category as in Overture or None, latitude, longitude, address, city, label, phone, website)."""
    import duckdb

    db = duckdb.connect()
    db.execute("set memory_limit='4GB'")
    if remote:
        db.execute("install httpfs; load httpfs; set s3_region='us-west-2'; set s3_endpoint='s3.us-west-2.amazonaws.com'; set s3_url_style='path'")
    w, s, e, n = bbox
    where = f"longitude between {w} and {e} and latitude between {s} and {n} and date_closed is null" + (f" and country = '{country}'" if country else "")
    # Many unrelated names on one exact point: made-up positions.
    cur = db.execute(f"""select name, label, latitude, longitude, address, locality, tel, website, cast(date_refreshed as varchar) from (select *, cast(fsq_category_labels as varchar) as label, count(*) over (partition by round(latitude, 5), round(longitude, 5)) as crowd from read_parquet('{source}') where {where})
        where crowd < {CROWD} and name is not null""")
    while rows := cur.fetchmany(50_000):
        for name, label, lat, lon, addr, city, tel, web, seen in rows:
            yield name, fsq.category(label, seen), lat, lon, addr, city, fsq.leaf(label), tel, web


def read_overture(source: str, bbox: list[float], country: str | None, remote: bool):
    import duckdb

    db = duckdb.connect()
    db.execute("set memory_limit='4GB'")
    if remote:
        db.execute("install httpfs; load httpfs; set s3_region='us-west-2'")
    w, s, e, n = bbox
    # Of the unsure ones, those that do not even know what they are must have an address.
    where = f"(confidence >= {MIN_CONFIDENCE} or confidence >= {LOW_CONFIDENCE} and (basic_category is not null or confidence >= 0.2 and addresses[1].freeform is not null)) and bbox.xmin between {w} and {e} and bbox.ymin between {s} and {n} and coalesce(operating_status, 'open') <> 'permanently_closed'"
    if country:
        where += f" and addresses[1].country = '{country}'"
    cur = db.execute(f"""select coalesce(names.common['en'], names.primary), basic_category, taxonomy.hierarchy, confidence, bbox.ymin, bbox.xmin,
        addresses[1].freeform, addresses[1].locality, addresses[1].region, phones[1], websites[1], brand.names.primary, addresses[1].postcode
        from read_parquet('{source}', hive_partitioning=1) where {where}""")
    while rows := cur.fetchmany(50_000):
        yield from rows


STATES = {"DL": "Delhi", "UP": "Uttar Pradesh", "HR": "Haryana", "MH": "Maharashtra", "KA": "Karnataka", "TN": "Tamil Nadu", "TG": "Telangana", "TS": "Telangana", "AP": "Andhra Pradesh",
          "GJ": "Gujarat", "RJ": "Rajasthan", "WB": "West Bengal", "MP": "Madhya Pradesh", "KL": "Kerala", "PB": "Punjab", "BR": "Bihar", "OD": "Odisha", "OR": "Odisha", "JH": "Jharkhand",
          "CT": "Chhattisgarh", "CG": "Chhattisgarh", "UT": "Uttarakhand", "UK": "Uttarakhand", "HP": "Himachal Pradesh", "JK": "Jammu & Kashmir", "LA": "Ladakh", "GA": "Goa", "AS": "Assam",
          "TR": "Tripura", "ML": "Meghalaya", "MN": "Manipur", "MZ": "Mizoram", "NL": "Nagaland", "AR": "Arunachal Pradesh", "SK": "Sikkim", "CH": "Chandigarh", "PY": "Puducherry",
          "AN": "Andaman & Nicobar", "DN": "Dadra & Nagar Haveli", "DH": "Dadra & Nagar Haveli and Daman & Diu", "DD": "Daman & Diu", "LD": "Lakshadweep"}


# --- Merge and write -------------------------------------------------------------------------------------------------

def build(dest: pathlib.Path, overture, osm: tuple[list, list, list], region: dict, version: int, log=print, foursquare=()) -> dict:
    pois, areas, roads = osm
    grid: dict[int, list[int]] = defaultdict(list)
    for i, p in enumerate(pois):
        p["n"] = norm(p["name"])
        grid[quadkey(p["lat"], p["lon"])].append(i)

    def osm_twin(n: str, lat: float, lon: float, icon: str = ""):
        """The OSM object that is this same place: same name (or one contains the other) within 300 m."""
        seen, best, best_d = set(), None, 300.0
        for dy in (-0.0025, 0, 0.0025):
            for dx in (-0.0025, 0, 0.0025):
                q = quadkey(lat + dy, lon + dx)
                if q in seen:
                    continue
                seen.add(q)
                for i in grid.get(q, ()):
                    m = pois[i]["n"]
                    if pois[i]["icon"] in TRANSIT and icon not in TRANSIT:
                        continue  # "Cashify Kiosk - Rajiv Chowk Metro Station" is not the station
                    if m == n or (len(m) >= 5 and len(n) >= 5 and (m in n or n in m)):
                        d = meters(lat, lon, pois[i]["lat"], pois[i]["lon"])
                        if d < best_d and (m == n or d < 150):
                            best, best_d = i, d
        return best

    labels, area_ids = {}, {}
    rows: dict[int, list] = defaultdict(list)
    stats = defaultdict(int)

    def lid(table, text):
        return None if not text else table.setdefault(text, len(table) + 1)

    def add(name, icon, label, rank, lat, lon, addr, area, tel, web, ref, extra):
        rows[quadkey(lat, lon)].append((name, ICONS.index(icon) if isinstance(icon, str) else icon, lid(labels, label), max(0, min(100, round(rank))),
                                        round(lat * 1e6), round(lon * 1e6), addr or None, lid(area_ids, area), tel, web, ref, extra))

    icon_no = {k: i for i, k in enumerate(ICONS)}
    dup: set = set()
    exact: dict[str, list] = defaultdict(list)  # buildings, societies and chowks: small enough to stand for an address
    overture = [r for r in overture if tidy_name(r[0] or "")]
    pins: dict[str, list] = defaultdict(list)
    for r in overture:
        if len(r) > 12 and (code := re.sub(r"\s", "", r[12] or "")) and re.fullmatch(r"[1-8]\d{5}", code) and r[3] >= MIN_CONFIDENCE:
            pins[code].append((r[4], r[5]))
    # Last of all what only Foursquare has. Blocks of flats have their own way in, below.
    flats = []
    for name, category, lat, lon, addr, city, *more in foursquare:
        if category and more and category not in homes.CATEGORIES:
            if tidy_name(name):
                overture.append((name, category, ["", more[0]], FOURSQUARE_CONFIDENCE, lat, lon, addr, city, None, more[1], more[2], None))
        else:
            flats.append((name, category, lat, lon, addr, city))
    foursquare = flats
    residences: list = []  # (name, kind, lat, lon, confidence, address, city)
    city_of = Nearest(((a[0], a[2], a[3], city_reach(a[1], a[4])) for a in areas if a[1] in ("city", "town")), 60_000)
    votes: dict = defaultdict(lambda: defaultdict(int))  # OpenStreetMap towns do not say their state: the shops there do
    for r in overture:
        code = (r[8] or "").split("-")[-1]
        if code in STATES:
            votes[city_of(r[4], r[5])][STATES[code]] += 1
    state_of = {c: max(v, key=v.get) for c, v in votes.items()}
    town_names = {norm(a[0]) for a in areas if a[1] in ("city", "town")}

    def town(lat, lon):
        """"Indore, Madhya Pradesh" for any spot."""
        c = city_of(lat, lon)
        return ", ".join(x for x in (c, state_of.get(c, "") if norm(c or "") not in ("delhi", "new delhi") else "") if x)

    scratch = dest.with_suffix(".mentions")
    scratch.unlink(missing_ok=True)
    mentions = localities.Mentions(str(scratch))
    # What is known already, by spelling-free name: an address must not add it again.
    known_names: dict[str, list] = defaultdict(list)
    sights: dict[str, list] = defaultdict(list)  # "near Red Fort" does not make Red Fort a neighbourhood
    # Businesses without a real address are often pinned to one spot in the middle of the city: many unrelated
    # names on exactly the same point. Their position means nothing, so they are left out.
    # The unsure ones do not count against the others.
    crowd: dict = defaultdict(int)
    solid_crowd: dict = defaultdict(int)
    for r in overture:
        spot = (round(r[4], 5), round(r[5], 5))
        crowd[spot] += 1
        if r[3] >= MIN_CONFIDENCE:
            solid_crowd[spot] += 1
    # Best entry first, so duplicates are dropped in favour of it. Taken off the end to free memory: a country is millions.
    overture.sort(key=lambda r: r[3])
    # Sights, malls, parks and stations exist once: remember where, OpenStreetMap's (precise) ones first.
    landmarks: dict[str, list] = defaultdict(list)
    for p in pois:
        if is_landmark(p["icon"]):
            landmarks[landmark_key(p["n"])].append((p["lat"], p["lon"], 2_000 if p["icon"] in ("park", "garden", "bus") else 15_000))

    def note_name(name, lat, lon, always=False):
        key = localities.canon(name)
        # A shop called "Swagat Society" does not stand for the society; a mall or an arcade is itself.
        if always or localities.SUFFIX.get(localities.canon(name.split()[-1])) == "building":
            known_names[key].append((lat, lon))

    # What is there already: an unsure entry is often a second page of a shop that is known. The same name within about
    # a kilometre, or a longer or shorter form of it within 120 m.
    same: set = set()
    close_by: dict = defaultdict(list)

    def take_note(n, lat, lon):
        same.add((n, math.floor(lat * 100), math.floor(lon * 100)))
        if len(n) >= 6:
            close_by[(math.floor(lat * 800), math.floor(lon * 800))].append((n, lat, lon))

    def there_already(n, lat, lon):
        y, x = math.floor(lat * 100), math.floor(lon * 100)
        if any((n, y + dy, x + dx) in same for dy in (-1, 0, 1) for dx in (-1, 0, 1)):
            return True
        y, x = math.floor(lat * 800), math.floor(lon * 800)
        return len(n) >= 6 and any((m in n or n in m) and meters(lat, lon, a, o) < 120
                                   for dy in (-1, 0, 1) for dx in (-1, 0, 1) for m, a, o in close_by.get((y + dy, x + dx), ()))

    lost: list = []  # pinned on a made-up spot, but with an address
    while overture:
        name, category, hierarchy, conf, lat, lon, addr, city, state, tel, web, brand, *_ = overture.pop()
        name = tidy_name(name)
        if (solid_crowd if conf >= MIN_CONFIDENCE else crowd).get((round(lat, 5), round(lon, 5)), 0) >= CROWD:
            stats["misplaced"] += 1
            if addr and category and conf >= MIN_CONFIDENCE:
                lost.append((name, category, hierarchy, conf, lat, lon, addr, city, state, tel, web, brand))
            continue
        n = norm(name)
        key = (n, round(lat * 1500), round(lon * 1500))  # the same business listed twice at one address
        if key in dup:
            stats["duplicate"] += 1
            continue
        dup.add(key)
        if conf < MIN_CONFIDENCE and category not in homes.CATEGORIES and there_already(n, lat, lon):
            stats["duplicate"] += 1
            continue
        if home := homes.kind_of(name, category, bool(tel or web)):
            residences.append((home[1], home[0], lat, lon, conf, addr or "", city or ""))
            continue
        if category in ("lodging", "private_lodging") and not (tel or web or homes.STAY.search(name)) and (homes.is_address(name) or homes.EVERYDAY.search(name)):
            continue
        hierarchy = hierarchy or []
        icon, weight = OVERTURE.get(category or "") or GROUPS.get(hierarchy[0] if hierarchy else "", ("briefcase", 5))
        label = pretty(hierarchy[-1] if hierarchy else category)
        tel, web = phone(tel), website(web)
        if conf < MIN_CONFIDENCE:
            weight = min(weight, 24)  # nothing unsure is a landmark
        rank = weight + (conf - MIN_CONFIDENCE) * 34 + (7 if brand else 0) + (3 if web else 0) + (1 if tel else 0)
        ref, alt = None, ""
        if icon == "fuel" and LPG.search(name):
            icon, label, rank = "shop", "Gas agency", rank - 20  # cooking gas: nobody can fill up a car there
        twin = osm_twin(n, lat, lon, icon)
        if icon == "airport" and twin is None:
            rank -= 45  # OpenStreetMap has every real one
        if twin is None and is_landmark(icon):
            near = landmarks[landmark_key(n)]
            if any(meters(lat, lon, a, o) < radius for a, o, radius in near):
                stats["duplicate"] += 1
                continue
            near.append((lat, lon, 6_000))
        if category == "historic_site" and twin is None and not homes.is_sight(name):
            # A place somebody lives in or a private spot: no castle for "Silver Pearl", nothing at all for "Home".
            if len(n) >= 5 and not (homes.PRIVATE.search(name) or homes.EVERYDAY.search(name) or homes.is_address(name)) and n != norm(city or "") and conf >= 0.45:
                residences.append((homes.tidy(name), "block of flats", lat, lon, conf, addr or "", city or ""))
            continue
        if twin is not None:
            o = pois[twin]
            lat, lon, ref = o["lat"], o["lon"], o["ref"]
            rank += 10
            if o.get("used"):
                stats["duplicate"] += 1
                continue
            o["used"] = True
            tel, web, addr = tel or o["phone"], web or o["web"], addr or o["addr"]
            stats["matched"] += 1
            alt = o.get("alt", "")
            if o["icon"] in TRANSIT:
                icon, label = o["icon"], o["label"]
            if o["icon"] == icon and len(o["n"]) >= 4 and f"{n} ".startswith(o["n"] + " ") and o["n"] != n:
                name, alt = o["name"], f"{alt} {name}"  # "Domino's Pizza | Soch, Regal Cinema, CP" is "Domino's Pizza"
        if addr:
            mentions.add(addr, city or "", lat, lon)
        note_name(name, lat, lon)
        if is_landmark(icon):
            sights[localities.canon(name)].append((lat, lon))
        region_name = "" if norm(city or "") in ("delhi", "new delhi") else STATES.get((state or "").split("-")[-1], "")
        where = ", ".join(dict.fromkeys(x for x in ((city or "").strip().title() if (city or "").isupper() or (city or "").islower() else (city or "").strip(), region_name) if x))
        if norm(city or "") not in town_names:
            where = town(lat, lon) or where  # "Opp. Kargil Chowk" is not a city
        addr = re.sub(r"\s+", " ", addr or "").strip(" ,")[:110]
        add(name, icon_no[icon], label, rank, lat, lon, addr, where, tel, web, ref, " ".join(x for x in (alt, brand if brand and norm(brand) not in n else "", WORDS.get(icon, "")) if x))
        take_note(n, lat, lon)
        stats["overture" if conf >= MIN_CONFIDENCE else "unsure" if conf >= LOW_CONFIDENCE else "foursquare"] += 1
    weights = {}
    for icon, w in [*OVERTURE.values(), *GROUPS.values()]:
        weights[icon] = max(w, weights.get(icon, 0))
    weights.update({"rail-metro": 54, "rail": 52})
    known: dict = defaultdict(list)  # a hospital mapped both as a point and as grounds is one hospital
    by_kind: dict = defaultdict(list)
    for p in sorted(pois, key=lambda p: (bool(p.get("nameless")), not p.get("used"))):
        spots = known[(p["n"], p["icon"])]
        twice = any(meters(p["lat"], p["lon"], *s) < 400 for s in spots)
        spots.append((p["lat"], p["lon"]))
        if p.get("nameless"):
            what, near = NAMELESS[p["icon"]]
            twice = any(meters(p["lat"], p["lon"], *s) < near for s in by_kind.get((p["icon"], math.floor(p["lat"] * 200), math.floor(p["lon"] * 200)), ()))
            if not twice:
                stats["nameless"] += 1
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                by_kind[(p["icon"], math.floor(p["lat"] * 200) + dy, math.floor(p["lon"] * 200) + dx)].append((p["lat"], p["lon"]))
        if not p.get("used") and not twice:
            building_soon = p["label"] == "Station under construction"
            if is_landmark(p["icon"]):
                sights[localities.canon(p["name"])].append((p["lat"], p["lon"]))
            note_name(p["name"], p["lat"], p["lon"], always=p["icon"] in ("park", "bus", "shopping-mall"))
            add(p["name"], icon_no[p["icon"]], p["label"], 30 if building_soon else weights.get(p["icon"], 16) + (0 if p["label"] == "Bus stop" or p.get("nameless") else 16), p["lat"], p["lon"], p["addr"], town(p["lat"], p["lon"]), p["phone"], p["web"], p["ref"],
                " ".join(x for x in (p.get("alt", ""), p["brand"] if norm(p["brand"]) not in p["n"] else "", WORDS.get(p["icon"], "")) if x))
            stats["osm"] += 1
    seen_areas: dict = {}
    # The best known kind first; a neighbourhood mapped as a point and as an outline is one, and so are a city and its district.
    for a in sorted(areas, key=lambda a: (-PLACE_KINDS[a[1]][1], a[5] % 10)):
        name, kind, lat, lon, population, ref, *alt = a
        near = {"district": 60_000, "subdistrict": 25_000, "junction": 500, "society": 300, "building": 150}.get(kind, 3_000)
        if any(meters(lat, lon, *p) < near for p in seen_areas.setdefault(norm(name), [])):
            continue
        seen_areas[norm(name)].append((lat, lon))
        note_name(name, lat, lon, always=True)
        icon, rank = PLACE_KINDS[kind]
        if kind in ("junction", "society", "building"):
            ref = None  # the base map does not draw these, so the app does
            exact[localities.canon(name)].append((lat, lon))
            alt = [" ".join(x for x in (*alt, WORDS[icon]) if x)]
        add(name, icon_no[icon], KIND_LABEL.get(kind) or pretty(kind),
            rank + min(12, math.log10(population + 1) * 2 if population else 0) - (0 if population or kind not in ("city", "town") else 6), lat, lon, None, None if kind in ("city", "town") and city_of(lat, lon) == name and not state_of.get(name) else state_of.get(name) if kind == "city" else town(lat, lon), None, None, ref, " ".join(alt))
        stats["areas"] += 1
    # One entry per street and ~5 km square: the longest piece's midpoint.
    best_road: dict = {}
    for name, kind, lat, lon, size, ref in roads:
        k = (norm(name), quadkey(lat, lon, 13))
        if k not in best_road or size > best_road[k][4]:
            best_road[k] = (name, kind, lat, lon, size, ref)
    for name, kind, lat, lon, _, ref in best_road.values():
        note_name(name, lat, lon, always=True)
        add(name, icon_no["road"], "Road", ROADS[kind], lat, lon, None, town(lat, lon), None, None, ref, "")
        stats["roads"] += 1

    # Societies, blocks and junctions that were filed under something else, the surest first.
    for name, category, lat, lon, addr, city in foursquare:
        name = tidy_name(name)
        if name and category and (home := homes.kind_of(name, category)):
            residences.append((home[1], home[0], lat, lon, 0.3, addr or "", city or ""))
        if addr:
            mentions.add(addr, city or "", lat, lon)
    near_home = {"society": 400, "building": 300, "block of flats": 2_500, "junction": 700}
    for name, kind, lat, lon, conf, addr, city in sorted(residences, key=lambda r: (r[1] == "block of flats", -r[4])):
        if addr:
            mentions.add(addr, city, lat, lon)
        key = localities.canon(name)
        if any(meters(lat, lon, *p) < near_home[kind] for p in known_names.get(key, ())):
            stats["duplicate"] += 1
            continue
        known_names[key].append((lat, lon))
        exact[key].append((lat, lon))
        icon, rank = PLACE_KINDS["building" if kind == "block of flats" else kind]
        label = {"society": "Housing society", "block of flats": "Building"}.get(kind) or pretty(kind)
        if name.islower():
            name = name.title()
        add(name, icon_no[icon], label, rank + 4 * conf, lat, lon, re.sub(r"\s+", " ", addr).strip(" ,")[:110], town(lat, lon), None, None, None, WORDS.get(icon, ""))
        stats["homes"] += 1

    # What only the addresses know: Khajrana, Vraj Chowk, Swagat Society.
    reach = {"junction": 700, "society": 500, "area": 2_500, "building": 400, "street": 7_000, "locality": 2_500}
    region_words = {localities.canon(x) for x in (*STATES.values(), region["name"], "Gujrat", "Bharat")} | {localities.canon(a[0]) for a in areas if a[1] == "city"}
    mined = mentions.places(skip=lambda key, kind, lat, lon: any(meters(lat, lon, *p) < reach[kind] for p in (*known_names.get(key, ()), *(sights.get(key, ()) if kind == "locality" else ()))), ignore=region_words)
    scratch.unlink(missing_ok=True)
    for name, kind, lat, lon, n, alt in mined:
        icon, rank = ("road", 20) if kind == "road" else PLACE_KINDS[kind]
        rank += min({"locality": 20, "junction": 16}.get(kind, 8), 3 * math.log2(n))
        label = {"road": "Road", "society": "Housing society"}.get(kind) or pretty(kind)
        add(name, icon_no[icon], label, rank, lat, lon, None, town(lat, lon), None, None, None, " ".join(x for x in (alt, WORDS.get(icon, "")) if x))
        stats["from addresses"] += 1
        if kind in ("junction", "society", "building"):
            exact[localities.canon(name)].append((lat, lon))

    # Businesses pinned on a made-up spot go to the building, society or chowk their address names, when there is one of
    # that name around.
    for name, category, hierarchy, conf, lat, lon, addr, city, state, tel, web, brand in lost:
        for spot_kind, spot_name in localities.named_in(addr, localities.plain(city or "")):
            spots = [p for p in exact.get(localities.canon(spot_name), ()) if meters(lat, lon, *p) < 30_000] if spot_kind in ("building", "society", "junction") else []
            if spots and all(meters(*spots[0], *p) < 400 for p in spots) and not there_already(norm(name), *spots[0]):
                icon, weight = OVERTURE.get(category) or GROUPS.get((hierarchy or [""])[0], ("briefcase", 5))
                a, o = spots[0]
                add(name, icon_no[icon], pretty((hierarchy or [category])[-1]), min(weight, 24), a, o, re.sub(r"\s+", " ", addr).strip(" ,")[:110], town(a, o), phone(tel), website(web), None, WORDS.get(icon, ""))
                take_note(norm(name), a, o)
                stats["placed by address"] += 1
                break

    # PIN codes, in the middle of the businesses that have them.
    for code, points in pins.items():
        spot = localities.middle(points)
        if len(points) >= 5 and sorted(meters(*spot, *p) for p in points)[len(points) // 2] < 8_000:
            # 0: not an object of the map, and not one to draw on it either.
            add(code, icon_no["locality"], "PIN code", 50, *spot, None, town(*spot), None, None, 0, "pincode pin code postal")
            stats["pin codes"] += 1

    # The locality of every row: shown where there is no address, and searchable ("pharmacy palanpur").
    around = {"suburb": 1_800, "quarter": 1_200, "neighbourhood": 1_000, "village": 1_500, "hamlet": 800, "locality": 900, "borough": 2_000}
    locality_of = Nearest([*((a[0], a[2], a[3], around[a[1]]) for a in areas if a[1] in around),
                           *((m[0], m[2], m[3], 700 + 60 * math.log2(m[4])) for m in mined if m[1] == "locality" and m[4] >= 8)], 2_500, limit=1.0)

    dest.unlink(missing_ok=True)
    db = sqlite3.connect(dest)
    db.executescript(f"""
        pragma page_size=8192; pragma journal_mode=off; pragma synchronous=off;
        create table meta(key text primary key, value text) without rowid;
        create table label(id integer primary key, text text);
        create table area(id integer primary key, text text);
        create table place(id integer primary key, name text, icon int, label int, rank int, lat int, lon int, addr text, area int, phone text, web text, osm int);
        create virtual table search using fts5(name, extra, content='', columnsize=0, detail=column, prefix='2 3 4', tokenize="{TOKENIZER}");
        create table prominent(id integer primary key, place int);
        create virtual table top using fts5(name, extra, content='', columnsize=0, detail=column, tokenize="{TOKENIZER}");
    """)
    area_text = {v: k for k, v in area_ids.items()}
    label_text = {v: k for k, v in labels.items()}
    total, prominent = 0, []
    for q in sorted(rows):
        # Most important first inside a tile, so the map can stop early.
        for seq, r in enumerate(sorted(rows.pop(q), key=lambda r: -r[3])):
            id_ = q << SEQ_BITS | seq
            part = locality_of(r[4] / 1e6, r[5] / 1e6) if ICONS[r[1]] not in ("city", "town") else None
            part = None if part == r[0] or norm(part or "") in norm(area_text.get(r[7], "")) else part
            db.execute("insert into place values(?,?,?,?,?,?,?,?,?,?,?,?)", (id_, *r[:6], r[6] or part, *r[7:11]))
            extra = " ".join(x for x in (r[11], label_text.get(r[2], ""), part or "", area_text.get(r[7], "")) if x)
            db.execute("insert into search(rowid, name, extra) values(?,?,?)", (id_, fold(r[0]), fold(extra)))
            if r[3] >= PROMINENT:
                prominent.append((-r[3], id_, r[0], extra))
            total += 1
    # Best first: a search for "taj mahal" reads the few best matches of the whole country and stops.
    for i, (_, id_, name, extra) in enumerate(sorted(prominent), 1):
        db.execute("insert into prominent values(?,?)", (i, id_))
        db.execute("insert into top(rowid, name, extra) values(?,?,?)", (i, fold(name), fold(extra)))
    stats["prominent"] = len(prominent)
    db.executemany("insert into label values(?,?)", label_text.items())
    db.executemany("insert into area values(?,?)", area_text.items())
    meta = {"schema": SCHEMA, "region": region["id"], "version": version, "icons": json.dumps(ICONS), "count": total,
            "attribution": "© OpenStreetMap contributors (ODbL), Overture Maps Foundation (CDLA-Permissive-2.0), Foursquare OS Places (Apache-2.0)"}
    db.executemany("insert into meta values(?,?)", [(k, str(v)) for k, v in meta.items()])
    db.execute("insert into search(search) values('optimize')")
    db.execute("insert into top(top) values('optimize')")
    db.commit()
    db.execute("vacuum")
    db.close()
    stats["total"] = total
    log(dict(stats))
    return dict(stats)


def sha256(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(8 << 20):
            h.update(chunk)
    return h.hexdigest()


def package(region: dict, db: pathlib.Path, out: pathlib.Path, version: int, count: int, part_size: int = PART_SIZE) -> dict:
    out.mkdir(parents=True, exist_ok=True)
    gz = out / f"places-{region['id']}-{version}.db.gz"
    with db.open("rb") as src, gz.open("wb") as raw, gzip.GzipFile(filename="", mode="wb", fileobj=raw, compresslevel=8, mtime=0) as dst:
        shutil.copyfileobj(src, dst, 8 << 20)
    parts = []
    with gz.open("rb") as f:
        while chunk := f.read(part_size):
            name = f"{gz.name}.{len(parts):02d}"
            (out / name).write_bytes(chunk)
            parts.append({"file": name, "size": len(chunk), "sha256": hashlib.sha256(chunk).hexdigest()})
    gz.unlink()
    area = {"id": region["id"], "name": region["name"], "bbox": region["bbox"], "version": version, "format": SCHEMA, "count": count,
            "size": db.stat().st_size, "sha256": sha256(db), "parts": parts}
    (out / "area.json").write_text(json.dumps(area, indent=1) + "\n", encoding="utf-8")
    return area


def merge(catalog: dict | None, area: dict) -> dict:
    """places.json with [area] added or replaced (other regions kept)."""
    areas = [a for a in (catalog or {}).get("areas", []) if a["id"] != area["id"]]
    return {"schema": 1, "areas": sorted(areas + [area], key=lambda a: a["id"])}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("region")
    ap.add_argument("--work", default="work")
    ap.add_argument("--out", default="dist")
    ap.add_argument("--pbf", help="use this OSM extract instead of downloading the region's")
    ap.add_argument("--foursquare", help="use this parquet file instead of the public copy of Foursquare OS Places")
    ap.add_argument("--overture", help="use this parquet file instead of the latest Overture release")
    ap.add_argument("--bbox", help="w,s,e,n (testing: a part of the region)")
    args = ap.parse_args()
    region = next((r for r in json.loads(REGIONS.read_text(encoding="utf-8"))["regions"] if r["id"] == args.region), None)
    if not region:
        raise SystemExit(f"unknown region '{args.region}'")
    if args.bbox:
        region = {**region, "bbox": [float(x) for x in args.bbox.split(",")]}
    work = pathlib.Path(args.work)
    work.mkdir(parents=True, exist_ok=True)
    pbf = pathlib.Path(args.pbf) if args.pbf else work / "region.osm.pbf"
    if not pbf.exists():
        print("downloading", region["pbf"], flush=True)
        with urllib.request.urlopen(region["pbf"]) as src, pbf.open("wb") as dst:
            shutil.copyfileobj(src, dst, 8 << 20)
    # Node positions go to disk for big extracts: a country does not fit in a small machine's memory.
    index = "flex_mem" if pbf.stat().st_size < 200e6 else f"sparse_file_array,{work / 'nodes.idx'}"
    osm = read_osm(pbf, index)
    print(f"osm: {len(osm[0]):,} pois, {len(osm[1]):,} areas, {len(osm[2]):,} road pieces", flush=True)
    source = args.overture or f"s3://{S3}/release/{latest_release()}/theme=places/type=place/*"
    print("overture:", source, flush=True)
    version = int(os.environ.get("PLACES_VERSION") or datetime.date.today().strftime("%Y%m%d"))
    db = work / "places.db"
    stats = build(db, read_overture(source, region["bbox"], region.get("country"), args.overture is None), osm, region, version,
                  foursquare=read_foursquare(args.foursquare or FOURSQUARE, region["bbox"], region.get("country"), args.foursquare is None))
    if not args.bbox and stats["total"] < region.get("minPlaces", 1):
        raise SystemExit(f"only {stats['total']:,} places: refusing to publish")
    area = package(region, db, pathlib.Path(args.out), version, stats["total"])
    print(f"{region['id']}: {area['count']:,} places, {area['size'] / 1e6:.0f} MB on the phone, {sum(p['size'] for p in area['parts']) / 1e6:.0f} MB download")
    if sys.platform == "linux":
        import resource
        print(f"most memory used: {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1e6:.1f} GB")


if __name__ == "__main__":
    main()
