"""Builds an offline place search index (WPSI1) from a Geofabrik OSM PBF extract.

Usage:
    python tools/search/build_index.py india --work work --out dist
    python tools/search/build_index.py monaco --work work --out dist

Requires `pyosmium` in CI (installed by .github/workflows/search-index.yml). Pure helper functions
(`normalize`, `write_index`, `merge_catalog`) have zero native dependencies and are unit-tested by pytest.
"""
from __future__ import annotations

import argparse
import datetime
import gzip
import hashlib
import json
import os
import pathlib
import re
import shutil
import unicodedata
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[2]
REGIONS = ROOT / "tools" / "routing" / "regions.json"

PLACE_RANK = {
    "city": 2,
    "town": 6,
    "suburb": 10,
    "quarter": 12,
    "village": 14,
    "neighbourhood": 16,
    "hamlet": 20,
    "locality": 22,
}
AMENITY_RANK = {
    "hospital": 8,
    "university": 10,
    "college": 14,
    "school": 16,
    "fuel": 18,
    "bank": 22,
    "atm": 26,
    "pharmacy": 20,
    "clinic": 18,
    "dentist": 22,
    "police": 18,
    "fire_station": 18,
    "bus_station": 10,
    "marketplace": 16,
    "place_of_worship": 18,
    "restaurant": 22,
    "cafe": 22,
    "fast_food": 24,
    "bar": 24,
    "pub": 24,
    "library": 18,
    "post_office": 20,
    "parking": 22,
    "theatre": 18,
    "cinema": 18,
}
BUILDING_TYPES = {"office", "commercial", "retail", "apartments", "mall", "public", "civic", "hospital", "hotel", "university", "school"}


def normalize(s: str) -> str:
    nfd = unicodedata.normalize("NFD", s.lower())
    stripped = "".join(ch for ch in nfd if unicodedata.category(ch) != "Mn")
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9 ]+", " ", stripped)).strip()


def _clean(s: str) -> str:
    return s.replace("\t", " ").replace("\n", " ").replace("\r", " ").strip()


def write_index(dest: pathlib.Path, rows: list[tuple[str, str, str, float, float, int]]) -> int:
    """Writes a sorted WPSI1 index file (name, subtitle, category, lat, lon, rank) matching OfflinePlaceIndex.kt."""
    dest.parent.mkdir(parents=True, exist_ok=True)
    # Deduplicate by (normalized name, ~55 m lat/lon grid) keeping best (lowest) rank.
    junk = {"yes", "no", "building", "house", "shop", "unknown"}
    dedup: dict[tuple[str, int, int], tuple[str, tuple[str, str, str, float, float, int]]] = {}
    for row in rows:
        name, sub, cat, lat, lon, rank = row
        norm = normalize(name)
        if len(norm) < 2 or norm in junk:
            continue
        key = (norm, round(lat * 2000), round(lon * 2000))
        prev = dedup.get(key)
        if prev is None or rank < prev[1][5]:
            dedup[key] = (norm, (_clean(name), _clean(sub), _clean(cat), round(lat, 5), round(lon, 5), rank))

    groups: dict[str, list[bytes]] = {}
    for norm, (name, sub, cat, lat, lon, rank) in sorted(dedup.values(), key=lambda item: item[0]):
        prefix = norm[:2]
        line = f"{name}\t{sub}\t{cat}\t{lat}\t{lon}\t{rank}\n".encode("utf-8")
        groups.setdefault(prefix, []).append(line)

    bodies = {k: b"".join(v) for k, v in sorted(groups.items())}
    header = b""
    for _ in range(4):
        offset = len(header)
        lines = ["WPSI1\n"]
        for prefix, blob in bodies.items():
            lines.append(f"{prefix}\t{offset}\t{len(blob)}\n")
            offset += len(blob)
        lines.append("---\n")
        nxt = "".join(lines).encode("utf-8")
        if len(nxt) == len(header):
            header = nxt
            break
        header = nxt

    with dest.open("wb") as out:
        out.write(header)
        for blob in bodies.values():
            out.write(blob)
    return len(dedup)


def sha256(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(8 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def merge_catalog(catalog: dict | None, area: dict) -> dict:
    areas = [a for a in (catalog or {}).get("areas", []) if a["id"] != area["id"]]
    return {"schema": 1, "areas": sorted(areas + [area], key=lambda a: a["id"])}


def extract_osm_pbf(pbf: pathlib.Path) -> list[tuple[str, str, str, float, float, int]]:
    import osmium  # heavy optional dependency used in CI

    rows: list[tuple[str, str, str, float, float, int]] = []

    class Handler(osmium.SimpleHandler):
        def _visit(self, tags, lat: float, lon: float) -> None:
            name = tags.get("name:en") or tags.get("name")
            if not name:
                return
            place = tags.get("place")
            amenity = tags.get("amenity")
            shop = tags.get("shop")
            building = tags.get("building")
            railway = tags.get("railway")
            aeroway = tags.get("aeroway")
            tourism = tags.get("tourism")
            sub = ", ".join(x for x in (tags.get("addr:street"), tags.get("addr:city"), tags.get("is_in:state"), tags.get("addr:state")) if x)
            if place in PLACE_RANK:
                rows.append((name, sub, place.replace("_", " ").title(), lat, lon, PLACE_RANK[place]))
            elif aeroway == "aerodrome":
                iata = tags.get("iata")
                label = f"{name} ({iata})" if iata else name
                rows.append((label, sub, "Airport", lat, lon, 4))
            elif railway in ("station", "halt"):
                rows.append((name, sub, "Station", lat, lon, 8 if railway == "station" else 16))
            elif amenity in AMENITY_RANK:
                rows.append((name, sub, amenity.replace("_", " ").title(), lat, lon, AMENITY_RANK[amenity]))
            elif shop:
                cat = "Shop" if shop == "yes" else shop.replace("_", " ").title()
                rank = 20 if shop in ("supermarket", "mall", "department_store") else 24
                rows.append((name, sub, cat, lat, lon, rank))
            elif tourism in ("attraction", "museum", "viewpoint", "hotel"):
                rows.append((name, sub, tourism.title(), lat, lon, 14 if tourism == "attraction" else 18))
            elif building in BUILDING_TYPES:
                rows.append((name, sub, building.replace("_", " ").title(), lat, lon, 26))

        def node(self, n):
            if n.location.valid() and ("name" in n.tags or "name:en" in n.tags):
                self._visit(n.tags, n.location.lat, n.location.lon)

        def way(self, w):
            if not ("name" in w.tags or "name:en" in w.tags):
                return
            if not any(k in w.tags for k in ("shop", "amenity", "building", "tourism", "aeroway", "railway")):
                return
            lats, lons = [], []
            for nd in w.nodes:
                if nd.location.valid():
                    lats.append(nd.location.lat)
                    lons.append(nd.location.lon)
            if lats:
                self._visit(w.tags, sum(lats) / len(lats), sum(lons) / len(lons))

    Handler().apply_file(str(pbf), locations=True)
    return rows


def region(rid: str) -> dict:
    for r in json.loads(REGIONS.read_text(encoding="utf-8"))["regions"]:
        if r["id"] == rid:
            return r
    raise SystemExit(f"unknown region '{rid}'")


def package(r: dict, index_path: pathlib.Path, out: pathlib.Path, version: int) -> dict:
    out.mkdir(parents=True, exist_ok=True)
    gz_name = f"search-{r['id']}-{version}.wpsi.gz"
    gz_path = out / gz_name
    with index_path.open("rb") as src, gzip.GzipFile(filename="", mode="wb", fileobj=gz_path.open("wb"), compresslevel=6, mtime=0) as dst:
        shutil.copyfileobj(src, dst, 4 << 20)
    area = {
        "id": r["id"],
        "name": r["name"],
        "bbox": r["bbox"],
        "version": version,
        "file": gz_name,
        "downloadSize": gz_path.stat().st_size,
        "downloadSha256": sha256(gz_path),
        "indexSize": index_path.stat().st_size,
        "indexSha256": sha256(index_path),
    }
    (out / "area.json").write_text(json.dumps(area, indent=1) + "\n", encoding="utf-8")
    return area


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("region")
    ap.add_argument("--work", default="work")
    ap.add_argument("--out", default="dist-search")
    args = ap.parse_args()
    r = region(args.region)
    work = pathlib.Path(args.work)
    work.mkdir(parents=True, exist_ok=True)
    pbf = work / "region.osm.pbf"
    if not pbf.exists():
        print(f"downloading {r['pbf']}", flush=True)
        with urllib.request.urlopen(r["pbf"]) as src, pbf.open("wb") as dst:
            shutil.copyfileobj(src, dst, 8 << 20)
    rows = extract_osm_pbf(pbf)
    idx = work / "places.wpsi"
    count = write_index(idx, rows)
    version = int(os.environ.get("SEARCH_VERSION") or datetime.date.today().strftime("%Y%m%d"))
    area = package(r, idx, pathlib.Path(args.out), version)
    print(f"{r['id']}: {count:,} places, index {area['indexSize'] / 1e6:.1f} MB, download {area['downloadSize'] / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
