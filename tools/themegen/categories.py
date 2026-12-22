"""Place categories: which icon a place gets, which colour family the icon belongs to, and how important it is.

One table drives the map style (OpenMapTiles classes), the sprite sheets and the India places database
(Overture categories), so a cafe looks the same wherever it comes from.
"""
from __future__ import annotations

# family -> (day colour, night colour)
FAMILIES = {
    "food": ("#E0701A", "#FF9A4D"),
    "shop": ("#3E74E0", "#6FA0FF"),
    "health": ("#DB4256", "#FF7486"),
    "money": ("#1A8A72", "#4FCBAE"),
    "stay": ("#CB4490", "#F27FC0"),
    "transit": ("#2A66CF", "#66A0FF"),
    "auto": ("#566A88", "#93A9CC"),
    "edu": ("#8C6438", "#D9AA72"),
    "worship": ("#7F63B8", "#B49BEA"),
    "culture": ("#0B8C99", "#4CC9D6"),
    "outdoor": ("#2B8F49", "#6CCB83"),
    "civic": ("#556B80", "#9BB2C8"),
    "service": ("#667693", "#A2B1CC"),
}

# icon -> (family, OpenMapTiles classes/subclasses, zoom the icon may first appear at, is a landmark)
# `sub` entries match the POI subclass and win over class matches.
ICONS: dict[str, dict] = {
    # Transit
    "rail": dict(f="transit", c=[], sub=["station", "halt"], z=12),
    "rail-metro": dict(f="transit", c=[], sub=["subway", "light_rail", "monorail"], z=12),
    "airport": dict(f="transit", c=["aerodrome"], z=9),
    "bus": dict(f="transit", c=["bus"], z=16.5),
    "ferry": dict(f="transit", c=["ferry_terminal"], z=13),
    "taxi": dict(f="transit", c=["taxi"], z=16),
    "entrance": dict(f="transit", c=[], sub=["subway_entrance"], z=17),
    # Health
    "hospital": dict(f="health", c=[], sub=["hospital"], z=13),
    "doctor": dict(f="health", c=["hospital", "clinic", "doctors", "doctor"], z=15.5),
    "pharmacy": dict(f="health", c=["pharmacy"], z=15),
    "dentist": dict(f="health", c=["dentist"], z=16),
    "veterinary": dict(f="health", c=["veterinary"], z=16),
    # Culture and landmarks
    "attraction": dict(f="culture", c=["attraction"], z=14),
    "monument": dict(f="culture", c=["monument", "castle"], z=13.5),
    "historic": dict(f="culture", c=["archaeological_site", "ruins"], z=14),
    "museum": dict(f="culture", c=["museum"], z=13.5),
    "theatre": dict(f="culture", c=["theatre"], z=15),
    "cinema": dict(f="culture", c=["cinema"], z=15),
    "stadium": dict(f="culture", c=["stadium"], z=13),
    "zoo": dict(f="culture", c=["zoo"], z=13),
    "amusement-park": dict(f="culture", c=["theme_park", "water_park"], z=13),
    "art-gallery": dict(f="culture", c=["art_gallery"], sub=["gallery"], z=16.5),
    "music": dict(f="culture", c=["music", "nightclub"], z=16),
    "viewpoint": dict(f="outdoor", c=["viewpoint"], z=14.5),
    # Outdoors
    "park": dict(f="outdoor", c=["park"], z=14.5),
    "garden": dict(f="outdoor", c=["garden", "nature_reserve"], z=16),
    "playground": dict(f="outdoor", c=["playground"], z=17),
    "golf": dict(f="outdoor", c=["golf"], z=14),
    "swimming": dict(f="outdoor", c=["swimming", "swimming_pool"], z=17),
    "pitch": dict(f="outdoor", c=["pitch", "sports_centre"], z=16.5),
    "campsite": dict(f="outdoor", c=["campsite"], z=14),
    "beach": dict(f="outdoor", c=["beach"], z=13),
    # Education
    "college": dict(f="edu", c=["college", "university"], z=14.5),
    "school": dict(f="edu", c=["school", "kindergarten"], z=15.5),
    "library": dict(f="edu", c=["library"], sub=["library", "books"], z=16),
    # Worship
    "hinduism": dict(f="worship", c=[], sub=["hindu"], z=15),
    "religious-muslim": dict(f="worship", c=[], sub=["muslim"], z=15),
    "sikhism": dict(f="worship", c=[], sub=["sikh"], z=15),
    "religious-christian": dict(f="worship", c=[], sub=["christian"], z=15),
    "religious-buddhist": dict(f="worship", c=[], sub=["buddhist"], z=15),
    "religious-jewish": dict(f="worship", c=[], sub=["jewish"], z=15),
    "place-of-worship": dict(f="worship", c=["place_of_worship"], z=15.5),
    # Shopping
    "shopping-mall": dict(f="shop", c=[], sub=["mall", "department_store"], z=14),
    "grocery": dict(f="shop", c=["grocery"], sub=["supermarket"], z=15.5),
    "convenience": dict(f="shop", c=[], sub=["convenience", "general", "kiosk"], z=16.5),
    "clothing-store": dict(f="shop", c=["clothing_store"], z=16),
    "jewelry-store": dict(f="shop", c=[], sub=["jewelry", "watches"], z=16.5),
    "mobile-phone": dict(f="shop", c=[], sub=["mobile_phone", "electronics", "computer"], z=16.5),
    "furniture": dict(f="shop", c=[], sub=["furniture", "interior_decoration"], z=16.5),
    "hardware": dict(f="shop", c=[], sub=["hardware", "doityourself", "paint"], z=16.5),
    "optician": dict(f="shop", c=[], sub=["optician"], z=16.5),
    "florist": dict(f="shop", c=[], sub=["florist"], z=16.5),
    "gift": dict(f="shop", c=[], sub=["gift", "toys"], z=16.5),
    "shop": dict(f="shop", c=["shop", "alcohol_shop"], sub=["marketplace"], z=16),
    # Food
    "restaurant": dict(f="food", c=["restaurant"], z=15.5),
    "fast-food": dict(f="food", c=["fast_food"], sub=["food_court"], z=16),
    "cafe": dict(f="food", c=["cafe"], z=15.5),
    "bakery": dict(f="food", c=["bakery"], sub=["bakery", "confectionery"], z=16),
    "ice-cream": dict(f="food", c=["ice_cream"], z=16.5),
    "bar": dict(f="food", c=["bar", "beer", "pub"], z=16),
    # Money and stays
    "bank": dict(f="money", c=["bank"], z=16),
    "atm": dict(f="money", c=["atm"], z=16.5),
    "lodging": dict(f="stay", c=["lodging"], z=15),
    # Cars
    "fuel": dict(f="auto", c=["fuel"], z=14.5),
    "charging-station": dict(f="auto", c=[], sub=["charging_station"], z=15.5),
    "parking": dict(f="auto", c=["parking"], z=16),
    "car-repair": dict(f="auto", c=[], sub=["car_repair", "tyres"], z=16.5),
    "car": dict(f="auto", c=["car", "motorcycle"], sub=["car_rental", "car_parts"], z=16.5),
    # Civic and services
    "police": dict(f="civic", c=["police"], z=15),
    "fire-station": dict(f="civic", c=["fire_station"], z=15),
    "post": dict(f="civic", c=["post", "post_office"], z=16),
    "town-hall": dict(f="civic", c=["town_hall", "courthouse"], sub=["government"], z=15.5),
    "embassy": dict(f="civic", c=["embassy"], sub=["diplomatic"], z=15.5),
    "cemetery": dict(f="civic", c=["cemetery"], z=14.5),
    "toilet": dict(f="civic", c=["toilets"], z=17),
    "drinking-water": dict(f="civic", c=["drinking_water"], z=17.5),
    "beauty-salon": dict(f="service", c=["hairdresser"], sub=["beauty", "hairdresser"], z=16.5),
    "gym": dict(f="service", c=[], sub=["fitness_centre"], z=16.5),
    "laundry": dict(f="service", c=["laundry"], z=16.5),
    "suitcase": dict(f="service", c=[], sub=["travel_agency"], z=17),
    "industry": dict(f="service", c=[], sub=["industrial"], z=17),
    "briefcase": dict(f="service", c=["office"], z=16.5),
}
# Drawn only as sprites (used by the app's own overlays), never matched from the base tiles.
EXTRA_ICONS = {"building": "service", "star": "culture", "danger": "health", "information": "civic",
               # Traffic incidents
               "road-accident": "health", "roadblock": "health", "construction": "food", "caution": "food"}
# Street furniture that only adds noise.
HIDDEN_CLASSES = ["gate", "lift_gate", "bollard", "waste_basket", "shelter", "bicycle_parking", "motorcycle_parking",
                  "cycle_barrier", "stile", "sally_port", "toll_booth", "border_control", "bench", "recycling",
                  "information", "telephone", "reservoir", "swing_gate", "chain", "barrier", "vending_machine"]


def family(icon: str) -> str:
    return ICONS[icon]["f"] if icon in ICONS else EXTRA_ICONS[icon]


def all_icons() -> list[str]:
    return sorted([*ICONS, *EXTRA_ICONS])


def match_icon(fallback=""):
    """Style expression: POI feature -> sprite name."""
    subs: list = []
    seen: set[str] = set()
    for name, d in ICONS.items():
        s = [v for v in d.get("sub", []) if v not in seen]
        seen.update(s)
        if s:
            subs += [s, name]
    by_class: list = []
    seen_c: set[str] = set()
    for name, d in ICONS.items():
        c = [v for v in d["c"] if v not in seen_c]
        seen_c.update(c)
        if c:
            by_class += [c, name]
    return ["match", ["get", "subclass"], *subs, ["match", ["get", "class"], *by_class, fallback]]


def match_by_icon(values: dict[str, object], fallback):
    """Style expression keyed on the icon name (grouped, so the style stays small)."""
    groups: dict[str, list[str]] = {}
    lookup = {}
    for icon, v in values.items():
        k = repr(v)
        groups.setdefault(k, []).append(icon)
        lookup[k] = v
    out: list = []
    for k, icons in groups.items():
        out += [icons, lookup[k]]
    return out + [fallback]
