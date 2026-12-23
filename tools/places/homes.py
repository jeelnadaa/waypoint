"""Housing societies, apartment blocks and junctions that the business data files under something else (SPEC.md §7.3).

People pin the place they live in with whatever category is offered, so most Indian housing societies are in the data as a
"historic site", as "lodging" or as a "real estate service". Their positions are good (half within about 60 m), only the
kind is wrong: a society drawn as a castle or a hotel, or thrown away for its low confidence.
"""
from __future__ import annotations

import re

# Categories people use for the place they live in.
CATEGORIES = {"historic_site", "lodging", "private_lodging", "hotel", "real_estate_service", "apartment", "condominium", "housing_or_property_service", "park"}
# Of these, the ones where an entry with a low confidence is still worth reading.
UNSURE = ("historic_site", "lodging", "private_lodging", "real_estate_service", "apartment", "condominium", "housing_or_property_service")

TAIL = r"\W*(?:(?:(?:no|part|vibhag|phase|section|sector)\W*)?(?:\d{1,3}|[ivx]{1,4}|[a-h])\W*|part)?$"
SOCIETY = re.compile(
    r"\b(?:\w*society|socity|sociey|soc|re[sc]iden[cs]\w*|resindency|app?art\w*|app?tt?s?|flats?|enclave|heights|hights|bun?ga?lows?|banglows?|villas?|township|colony|duplex|row\W?houses?|"
    r"homes|tenam?e?ments?|tenements?|vihar|parisar|kunj|vatika|vatica|quarters|quaters|chawl|chs|chsl|co-?op(?:erative)?\W+(?:housing\W+)?soc\w*|housing\W+(?:society|scheme|board|complex))" + TAIL
    + r"|सोसा[इय]टी|अपार्टमेंट|कॉलोनी|સોસાયટી|એપાર્ટમેન્ટ|બંગલોઝ|ફ્લેટ", re.I)
# Said of homes and of other things too: enough only where nothing else speaks against it.
MAYBE = re.compile(r"\b(?:park|avenue|elegance|regency|greens?|gardens|nagar|puram|city|palace|nest|valley|exotica|elite|estate)" + TAIL, re.I)
BUILDING = re.compile(r"\b(?:towers?|plaza|arcade|complex|chambers|building|bldg|bhavan|bhawan|centre|center|square|mall|hub)" + TAIL, re.I)
JUNCTION = re.compile(r"\b(?:chowk|chouk|chok|chauraha|chorah|circle|(?:char|tran|panch)\W?rasta|cross\W?roads?|chok[dr]i|tiraha|naka)" + TAIL + r"|चौक$|चौराहा$|ચોક$|સર્કલ$|ચાર રસ્તા$", re.I)

STAY = re.compile(r"\b(?:hotels?|hostels?|motel|inn|oyo|p\.?\s?g|paying|guest|rooms?|stays?|lodge|lodging|resorts?|dormitory|dorm|treebo|fab\s?hotel|fabexpress|townhouse|collection o|capital o|spot on|suites?|"
                  r"service apartments?|serviced|homestay|airbnb|bnb|boys|girls|ladies|gents|dharamshala|dharmshala|atithi|yatri|restaurant|banquets?)\b", re.I)
SIGHT = re.compile(r"\b(?:fort|qila|killa|mahal|haveli|temple|mandir|dera(?:sar)?|jinalaya|masjid|mosque|church|gurudwara|dargah|tomb|maqbara|museum|statue|memorial|smarak|monument|samadhi|chhatri|step\W?well|vav|baoli|gate|"
                   r"darwaj[ao]|darwaza|gallery|caves?|stupa|ruins|ashram|lake|talav|talao|kund|ghat|river|dam|garden|bridge|flyover|overbridge|station|bus|airport|school|college|vidyalaya|hospital|university|institute|library|"
                   r"stadium|ground|club|hall|market|bazaa?r|village|gam|gaon|road|highway|office|bank|police|court|jail|zoo|gate no)\b", re.I)
# Not sights, though people file them so: a castle on "Lodhi road" helps nobody.
EVERYDAY = re.compile(r"\b(?:road|rd|highway|street|lane|gali|flyover|over\W?bridge|under\W?(?:pass|bridge)|parking|village|gam|gaon|police|office|bus|school|college|developers?|builders?|llp|ltd|properties|apartments?|society|"
                      r"plot|house no|flat no|near|opp(?:osite)?)\b|प्रॉपर्टी|પ્રોપર્ટી", re.I)
BUSINESS = re.compile(r"\b(?:pvt|ltd|limited|llp|inc|co|company|corp\w*|group|developers?|builders?|build\W?con|realt(?:y|ies|ors?)|reality|propert(?:y|ies)|real\W?estates?|estate agen\w*|brokers?|broking|dealers?|consult\w*|infra\w*|"
                      r"constructions?|projects?|solutions?|services?|agenc(?:y|ies)|traders?|trading|enterprises?|associates?|management|marketing|interiors?|architects?|studio|co-?work\w*|workspace|plots?|land|rent(?:al|als)?|"
                      r"resale|buy|sell|investments?|finance|loans?|shop|store|mart|salon|spa|gym|clinic|dr|cafe|foods?|bakers?|bakery|tailors?|electricals?|mobiles?|restaurant|hotel)\b", re.I)
# Someone's own house is nobody else's business.
PRIVATE = re.compile(r"\b(?:my|mera|our|mr|mrs|sweet)\b|\b(?:home|house|ghar|niwas|nivas|residence of|room)\W*(?:no\W*)?\d*$|'s\b|’s\b|@|https?:|\d{6,}", re.I)
FLAT = re.compile(r"^\W*(?:(?:flat|house|plot|block|bungalow|bunglow|h|b)\W*(?:no\W*)?)?[a-z]{0,2}\W?\d{1,4}[a-z]?(?:\W\d{1,4})?\W*[,:/ -]\s*(?=[^\W\d]{3})", re.I)
GATE = re.compile(r"\W+(?:main\W+|back\W+)?(?:gate|entrance|entry)(?:\W*(?:no\W*)?\d{1,2})?\W*$", re.I)
PART = re.compile(r"^(?:[a-h]|\d{1,2})\W?(?:block|wing|tower)\W+(?:of\W+)?(?=\w{3})|\W+(?:[a-h]|\d{1,2})\W?(?:block|wing)\W*$|\W+(?:block|wing)\W?(?:[a-h]|\d{1,2})\W*$", re.I)


def tidy(name: str) -> str:
    """The society itself: without the flat, the wing, the gate and the city behind a comma."""
    name = re.sub(r"[^\w\s.,&'’()/:@#-]", " ", name)
    name = re.sub(r"\s+", " ", name).strip(" .,-/:")
    if "," in name:  # "L 9, Akanksha Apartment, Sola Road"
        name = FLAT.sub("", name).strip(" .,-/:") or name
    head = name.split(",")[0].strip()
    if "," in name and not re.search(r"\d", head) and (SOCIETY.search(head) or MAYBE.search(head) or BUILDING.search(head)):
        name = head
    if re.search(r"\bsoc", name, re.I):
        name = re.sub(r"\W*\b(?:ltd|limited)\W*$", "", name, flags=re.I)
    for piece in (FLAT, PART, GATE, PART):
        shorter = piece.sub("", name).strip(" .,-/:#")
        if len(shorter) >= 4 and re.search(r"[^\W\d]{3}", shorter):
            name = shorter
    return name


def kind_of(name: str, category: str | None, contact: bool = False) -> tuple[str, str] | None:
    """(society | building | junction, its name) when an entry with this category is really where people live; else None.
    [contact]: it has a phone or a website, as a hotel called "Omkar Residency" has and an apartment block has not."""
    if category not in CATEGORIES:
        return None
    if contact and category in ("lodging", "private_lodging", "hotel") and re.search(r"\b(?:re[sc]iden[cs]\w*|homes|villas?|heights|palace|regency)" + TAIL, name, re.I):
        return None
    if PRIVATE.search(name) and not SOCIETY.search(name):
        return None
    clear = tidy(name)
    if len(clear) < 4 or PRIVATE.search(clear) and not SOCIETY.search(clear):
        return None
    if category in ("historic_site", "lodging", "real_estate_service") and JUNCTION.search(clear) and not (STAY.search(clear) or BUSINESS.search(clear)):
        return "junction", clear
    if STAY.search(name) or BUSINESS.search(SOCIETY.sub(" ", clear)):
        return None
    if category == "hotel":  # "Hotel Swagat Residency" and "Parth Residency" are hotels; "Satlaj Co-op Housing Society" is not
        return ("society", clear) if re.search(r"\b(?:society|soc|bun?ga?lows|flats|app?artments|colony|row\W?houses?)" + TAIL, clear, re.I) else None
    if SOCIETY.search(clear):
        return "society", clear
    if category == "park" or SIGHT.search(clear):
        return None
    if category in ("apartment", "condominium"):
        return "society", clear
    if BUILDING.search(clear):
        return "building", clear
    if category in ("historic_site", "lodging") and MAYBE.search(clear):
        return "society", clear
    return None


def is_address(name: str) -> bool:
    """Somebody's own door: "8/93, Aadarsh Nagar Road", "Z-25"."""
    return bool(FLAT.search(name) or re.fullmatch(r"[a-z]{0,2}\W?\d{1,4}[a-z]?", name.strip(), re.I))


def is_sight(name: str) -> bool:
    """Something worth a castle on the map, going by its name. "Silver Pearl" and "Riviera Blues" are just blocks of flats."""
    if FLAT.search(name) or EVERYDAY.search(name):
        return False
    return bool(SIGHT.search(name) or re.search(r"\b(?:palace|bagh|gumba[dz]|minar|heritage|jain|shri|shree|shrine|pol)\b|[^\x00-\x7f]", name, re.I))
