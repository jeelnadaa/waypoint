"""Areas, chowks, housing societies, buildings and streets that people name in addresses (SPEC.md §7.3).

OpenStreetMap knows few of them in many Indian cities, but shops write them down: "Shop 4, Anupam Plaza, near Yogi Chowk,
Palanpur". When several businesses that stand close together name the same thing, it is there, about in their middle.
A name whose mentions are spread out, or that only one business uses, is left out: no position is better than a wrong one.
"""
from __future__ import annotations

import math
import re
import sqlite3
import unicodedata
from collections import Counter, defaultdict

# Different spellings of the same word. Used for comparing names, never for showing them.
CANON = {
    "rd": "road", "raod": "road", "cir": "circle", "circal": "circle", "soc": "society", "socity": "society", "socy": "society", "apt": "apartment", "apts": "apartment", "appt": "apartment",
    "appartment": "apartment", "apartments": "apartment", "appartments": "apartment", "chok": "chowk", "chouk": "chowk", "chawk": "chowk", "chauk": "chowk", "chock": "chowk", "ngr": "nagar", "nager": "nagar",
    "bunglows": "bungalows", "bunglow": "bungalows", "bungalow": "bungalows", "banglows": "bungalows", "center": "centre", "bldg": "building", "comp": "complex", "cplx": "complex", "st": "street", "mkt": "market", "ind": "industrial",
    "towers": "tower", "houses": "house", "villas": "villa", "bazaar": "bazar", "flats": "flat", "cross": "crossing", "estates": "estate", "sec": "sector", "jn": "junction",
}
SUFFIX = {}
for kind, words in {
    "junction": "chowk circle rasta chauraha crossing junction naka jakatnaka patiya patia darwaja darwaza tiraha gate",
    "society": "society residency apartment enclave heights bungalows villa township colony flat duplex homes",
    "area": "nagar gam gaon vihar puram layout wadi estate gidc midc pura bazar",
    "building": "plaza arcade complex tower hub mall chambers building shoppers centre point square",
    "street": "road marg street lane gali sheri",
}.items():
    SUFFIX.update(dict.fromkeys(words.split(), kind))
GLUED = re.compile(r"^(\w{3,})(chowk|nagar|circle|jakatnaka)$")
#        mentions, how far from the middle half of them may be (m)
LIMITS = {"junction": (3, 350), "society": (2, 220), "area": (4, 900), "building": (3, 150), "street": (6, 1_600), "locality": (12, 1_300)}
KIND = {"junction": "junction", "society": "society", "area": "locality", "building": "building", "street": "road", "locality": "locality"}

CUT = re.compile(r"[,;|()\[\]\n\t/\\:]|#|\s-\s|\b(?:near(?:by|est)?|nr|opp(?:osite|osit|o)?|behind|beside|besides|b/h|bh|above|below|next to|in front of|adj(?:acent)?(?: to)?|off|at|between|and|to|from|towards|landmark|same|inside|on)\b\.?", re.I)
# Words that are part of an address but never of a name.
STOP = set("""shop shops office floor flr flor ground first second third fourth fifth sixth 1st 2nd 3rd 4th 5th 6th 7th 8th 9th 10th upper lower basement plot survey block wing no nos number num unit flat room gf ff sf fp tp tps
 house hno door dno gala godown shed level gr the a b c d e f g h of old new main opp near nr s p.o po post dist district taluka tal tehsil state pin pincode mob mobile phone tel""".split())
NOT_PLACE = set("""floor shop shops office plot near opp ltd limited pvt private llp inc co company bank atm hospital school college temple mandir station hotel restaurant petrol pump ground clinic showroom store
 stores india bharat highway hwy bypass gujarat maharashtra delhi haryana rajasthan karnataka punjab bihar kerala road rd street lane marg gali first second third fourth fifth upper lower basement wing block unit no number
 behind above below next front side opposite main building complex tower mall plaza arcade centre center shopping commercial east west north south area city village post office dist district taluka tehsil
 housing business jakat octroi brts commercial trade shoppers point hub market co-op coop op cooperative dmart d-mart university institute campus library stadium police masjid church gurudwara stop stand bus metro railway junction bridge flyover under corner service services solutions industries enterprise enterprises limited official""".split())
ROMAN = re.compile(r"^(?:\d{1,2}|i{1,3}|iv|v|a|b|c|d)$")


def plain(s: str) -> str:
    s = "".join(c for c in unicodedata.normalize("NFKD", s.lower()) if not unicodedata.combining(c))
    return re.sub(r"[^\w]+", " ", s).strip()


def canon(name: str) -> str:
    """One key for "Palanpur Jakat Naka", "Palanpur jakatnaka": spelling and spaces removed."""
    return "".join(CANON.get(w, w) for w in plain(name).split())


def skeleton(key: str) -> str:
    """Udhna / Udhana, Palasia / Palassia: the consonants."""
    s = re.sub(r"[aeiouhy]", "", key[1:].replace("w", "v").replace("z", "s").replace("x", "ks").replace("ck", "k"))
    return key[:1] + re.sub(r"(.)\1+", r"\1", s)


def show(words: list[str]) -> str:
    def cap(w):
        full = {"rd": "Road", "cir": "Circle", "soc": "Society", "apt": "Apartment", "appartment": "Apartment", "st": "Street"}.get(w.lower())
        return full or (w if any(c.isupper() for c in w[1:]) and not w.isupper() else w if w.isupper() and len(w) <= 3 else w[:1].upper() + w[1:].lower())
    return " ".join(cap(w) for w in words)


def named_in(address: str, city: str = ""):
    """(kind, name) of everything an address names."""
    for piece in CUT.split(address):
        words = [w.strip(".'\"`*-_&") for w in (piece or "").split()]
        words = [w for w in words if w]
        if not words or len(words) > 14:
            continue
        low = [CANON.get(w.lower(), w.lower()) for w in words]
        # "Sector 21", "Sector-62": the number is the name.
        m = re.search(r"\bsector[ -]?(\d{1,3}[a-z]?)\b", " ".join(low))
        if m:
            yield "area", f"Sector {m.group(1).upper()}"
            continue
        end = next((i for i in range(len(low) - 1, -1, -1) if low[i] in SUFFIX or GLUED.match(low[i])), None)
        if end is not None:
            glued = GLUED.match(low[end])
            if glued and low[end] not in SUFFIX:
                words[end:end + 1] = [glued.group(1), glued.group(2)]
                low[end:end + 1] = [glued.group(1), glued.group(2)]
                end += 1
            kind = SUFFIX[low[end]]
            start = end
            if low[end] in ("rasta", "naka") and end > 1 and low[end - 1] in ("char", "tran", "jakat", "octroi"):
                start -= 1
            while start > 0 and end - start < 4 and low[start - 1] not in STOP - ({"new", "old", "main"} if kind == "street" else {"new", "old"}) and not re.search(r"\d", low[start - 1]):
                start -= 1
            own = low[start:end]
            stop = end + 1
            if kind == "society" and stop < len(low) and ROMAN.match(low[stop]):
                stop += 1
            if kind == "junction" and {"metro", "station", "hospital", "school", "mall", "exit"} & set(own):
                continue  # a gate of something
            if own and any(len(w) > 2 for w in own) and not set(own) <= NOT_PLACE | STOP | {"char", "tran", city}:
                yield kind, show(words[start:stop])
            continue
        if len(words) <= 3 and not any(re.search(r"\d", w) or w in NOT_PLACE or w in STOP for w in low) and len("".join(low)) >= 3:
            yield "locality", show(words)


def meters(a, b) -> float:
    return math.hypot((a[0] - b[0]) * 111_195, (a[1] - b[1]) * 111_195 * math.cos(math.radians(a[0])))


def middle(points):
    lat, lon = sorted(p[0] for p in points), sorted(p[1] for p in points)
    return lat[len(lat) // 2], lon[len(lon) // 2]


def clusters(points: list[tuple], need: int, spread: float):
    """(lat, lon, mentions, all points around) of every spot where enough of [points] agree. The same name exists in many
    cities, so each step only looks at the neighbourhood of the busiest cell that is left."""
    size = 0.02
    cells = defaultdict(list)
    for p in points:
        cells[(math.floor(p[0] / size), math.floor(p[1] / size))].append(p)
    for y, x in sorted(cells, key=lambda c: (-len(cells[c]), c)):
        if not cells[(y, x)]:
            continue
        # 5 km is up to 3 cells up and down, and more of them sideways the further from the equator.
        wide = min(12, math.ceil(5_000 / (size * 111_195 * max(0.2, math.cos(math.radians(y * size)))))) + 1
        block = [(y + dy, x + dx) for dy in range(-4, 5) for dx in range(-wide, wide + 1) if cells.get((y + dy, x + dx))]
        spot = middle([p for c in block if abs(c[0] - y) <= 1 and abs(c[1] - x) <= 1 for p in cells[c]])
        around = [p for c in block for p in cells[c] if meters(p, spot) < 5_000]
        close = [p for p in around if meters(p, spot) < 2.5 * spread]
        if len(close) >= need and len(close) * 2 >= len(around):
            spot = middle(close)
            if sorted(meters(p, spot) for p in close)[len(close) // 2] <= spread:
                yield spot[0], spot[1], len(close), around
        gone = set(around)
        for c in block:
            cells[c] = [p for p in cells[c] if p not in gone]
        cells[(y, x)] = []


class Mentions:
    """Collects what addresses name. On disk: a country has tens of millions of mentions."""

    def __init__(self, path: str = ""):
        self.db = sqlite3.connect(path)
        self.db.executescript("pragma journal_mode=off; pragma synchronous=off; create table m(key text, kind text, name text, lat real, lon real)")
        self.batch: list = []

    def add(self, address: str, city: str, lat: float, lon: float):
        # Businesses in one building count once: rounded to about 11 m.
        for kind, name in set(named_in(address, plain(city))):
            self.batch.append((canon(name), kind, name, round(lat, 4), round(lon, 4)))
        if len(self.batch) > 50_000:
            self.flush()

    def flush(self):
        self.db.executemany("insert into m values(?,?,?,?,?)", self.batch)
        self.batch.clear()

    def places(self, skip=lambda key, kind, lat, lon: False, ignore=frozenset()):
        """[(name, kind, lat, lon, mentions, other spellings)], the most mentioned first."""
        self.flush()
        self.db.execute("create index if not exists k on m(key, kind)")
        found = []

        def finish(key, kind, group):
            need, spread = LIMITS[kind]
            if key in ignore or len(group) < need:
                return
            if kind == "locality" and len(key) < 4:
                need = 40
            spots = list(clusters(list(group), need, spread))
            for lat, lon, n, around in spots:
                # An area or street exists once per city: a few shops placed wrongly do not make a second one.
                if kind not in ("junction", "society", "building") and not re.search(r"\d", key) and any(m > 3 * n and meters((lat, lon), (a, o)) < 25_000 for a, o, m, _ in spots):
                    continue
                if skip(key, kind, lat, lon):
                    continue
                names = Counter(x for p in around for x in group[p])
                found.append((names.most_common(1)[0][0], kind, lat, lon, n, key))

        current, group = None, {}
        for key, kind, name, lat, lon in self.db.execute("select distinct key, kind, name, lat, lon from m order by key, kind"):
            if (key, kind) != current:
                if current:
                    finish(*current, group)
                current, group = (key, kind), {}
            group.setdefault((lat, lon), []).append(name)
        if current:
            finish(*current, group)
        self.db.close()

        # "Udhna" and "Udhana" next to each other are one place: the usual spelling is shown, both are searched.
        found.sort(key=lambda f: -f[4])
        kept, near = [], defaultdict(list)
        for name, kind, lat, lon, n, key in found:
            bones = skeleton(key)
            if len(bones) < 3:
                bones = key
            reach = max(400.0, LIMITS[kind][1] * 1.5)
            twin = next((k for k in near[bones] if (k[1] == kind or {k[1], kind} <= {"area", "locality"}) and meters((lat, lon), (k[2], k[3])) < reach
                         and re.findall(r"\d+", k[6]) == re.findall(r"\d+", key)), None)
            if twin:
                if name not in twin[5] and name != twin[0] and len(twin[5]) < 6:
                    twin[5].append(name)
                continue
            entry = (name, kind, lat, lon, n, [], key)
            kept.append(entry)
            near[bones].append(entry)
        return [(a, KIND[k], y, x, n, " ".join(alt)) for a, k, y, x, n, alt, _ in kept]
