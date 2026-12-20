"""Generate a MapLibre style.json for every theme pack from the "map" tokens in its theme.json.

Usage:  python tools/themegen/generate.py            (writes app/src/main/assets/themes/*/style.json)
        python tools/themegen/generate.py --check    (fails if a committed style.json is out of date)

Styles target the OpenMapTiles schema served by OpenFreeMap. The route line and the player arrow
are not part of the style: the app draws them at runtime.
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
THEMES = ROOT / "app" / "src" / "main" / "assets" / "themes"
TILES = "https://tiles.openfreemap.org/planet"
GLYPHS = "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf"
FONT_REGULAR = ["Noto Sans Regular"]
FONT_BOLD = ["Noto Sans Bold"]


def width(stops):
    return ["interpolate", ["exponential", 1.5], ["zoom"], *[v for s in stops for v in s]]


def line(id_, filter_, color, stops, minzoom=0, dash=None, cap="round"):
    layer = {
        "id": id_, "type": "line", "source": "openmaptiles", "source-layer": "transportation",
        "minzoom": minzoom, "filter": filter_,
        "layout": {"line-cap": cap, "line-join": "round"},
        "paint": {"line-color": color, "line-width": width(stops)},
    }
    if dash:
        layer["paint"]["line-dasharray"] = dash
        layer["layout"]["line-cap"] = "butt"
    return layer


def style(theme):
    m = theme["map"]
    minor = ["match", ["get", "class"], ["minor", "service", "track"], True, False]
    major = ["match", ["get", "class"], ["primary", "secondary", "tertiary"], True, False]
    high = ["match", ["get", "class"], ["motorway", "trunk"], True, False]
    path = ["match", ["get", "class"], ["path"], True, False]
    label = {"text-color": m["label"], "text-halo-color": m["labelHalo"], "text-halo-width": 1.4}
    layers = [
        {"id": "background", "type": "background", "paint": {"background-color": m["land"]}},
        {"id": "park", "type": "fill", "source": "openmaptiles", "source-layer": "park",
         "paint": {"fill-color": m["park"]}},
        {"id": "landcover-wood", "type": "fill", "source": "openmaptiles", "source-layer": "landcover",
         "filter": ["match", ["get", "class"], ["wood", "grass"], True, False],
         "paint": {"fill-color": m["park"], "fill-opacity": 0.7}},
        {"id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water",
         "filter": ["!=", ["get", "brunnel"], "tunnel"], "paint": {"fill-color": m["water"]}},
        {"id": "waterway", "type": "line", "source": "openmaptiles", "source-layer": "waterway",
         "paint": {"line-color": m["water"], "line-width": width([[8, 0.5], [16, 4]])}},
        {"id": "building", "type": "fill", "source": "openmaptiles", "source-layer": "building",
         "minzoom": 14, "paint": {"fill-color": m["building"]}},
        line("road-path", path, m["roadMinor"], [[14, 0.6], [18, 2]], minzoom=14, dash=[2, 2]),
        line("road-minor", minor, m["roadMinor"], [[12, 0.8], [14, 2.5], [18, 14]], minzoom=12, dash=m.get("minorDash")),
        line("road-major-casing", major, m["highwayCasing"], [[8, 1.2], [14, 6], [18, 26]], minzoom=8),
        line("road-major", major, m["roadMajor"], [[8, 0.8], [14, 4.5], [18, 22]], minzoom=8),
        line("road-highway-casing", high, m["highwayCasing"], [[5, 1.5], [14, 8], [18, 32]], minzoom=5),
        line("road-highway", high, m["highway"], [[5, 1], [14, 6], [18, 28]], minzoom=5),
        {"id": "water-name", "type": "symbol", "source": "openmaptiles", "source-layer": "water_name",
         "layout": {"text-field": ["get", "name"], "text-font": FONT_REGULAR, "text-size": 12,
                    "text-letter-spacing": 0.15},
         "paint": {**label, "text-color": m["label"]}},
        {"id": "road-name", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name",
         "minzoom": 13,
         "layout": {"symbol-placement": "line", "text-field": ["get", "name"], "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 13, 10, 18, 14],
                    "text-letter-spacing": 0.08},
         "paint": label},
        {"id": "place-minor", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 11,
         "filter": ["match", ["get", "class"], ["suburb", "neighbourhood", "village", "hamlet"], True, False],
         "layout": {"text-field": ["get", "name"], "text-font": FONT_REGULAR, "text-size": 12,
                    "text-transform": "uppercase", "text-letter-spacing": 0.12},
         "paint": label},
        {"id": "place-major", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "filter": ["match", ["get", "class"], ["city", "town"], True, False],
         "layout": {"text-field": ["get", "name"], "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 4, 11, 12, 18],
                    "text-letter-spacing": 0.06},
         "paint": label},
    ]
    return {
        "version": 8,
        "name": f"Waypoint {theme['name']}",
        "metadata": {"generated-by": "tools/themegen/generate.py", "theme": theme["id"]},
        "sources": {"openmaptiles": {"type": "vector", "url": TILES}},
        "glyphs": GLYPHS,
        "layers": layers,
    }


def main():
    check = "--check" in sys.argv
    stale = []
    for manifest in sorted(THEMES.glob("*/theme.json")):
        theme = json.loads(manifest.read_text(encoding="utf-8"))
        out = manifest.parent / theme.get("style", "style.json")
        text = json.dumps(style(theme), indent=1) + "\n"
        if check:
            if not out.exists() or out.read_text(encoding="utf-8") != text:
                stale.append(str(out))
        else:
            out.write_text(text, encoding="utf-8", newline="\n")
            print("wrote", out.relative_to(ROOT))
    if stale:
        print("Out of date (run tools/themegen/generate.py):", *stale, sep="\n  ")
        sys.exit(1)


if __name__ == "__main__":
    main()
