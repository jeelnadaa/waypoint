"""Generate MapLibre style.json files (plus optional day/night variants) for every theme pack from its theme.json.

Usage:  python tools/themegen/generate.py            (writes app/src/main/assets/themes/*/style*.json)
        python tools/themegen/generate.py --check    (fails if any generated style file is out of date)

Styles target the OpenMapTiles schema served by OpenFreeMap. No sprites are required: POIs, shields and
boundaries use crisp vector/symbol primitives. The route line and player arrow are drawn at runtime by the app.
"""
from __future__ import annotations

import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
THEMES_DIRS = [
    ROOT / "app" / "src" / "main" / "assets" / "themes",
    ROOT / "packs" / "themes",
]
TILES = "https://tiles.openfreemap.org/planet"
GLYPHS = "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf"
FONT_REGULAR = ["Noto Sans Regular"]
FONT_BOLD = ["Noto Sans Bold"]

NAME_EXPR = ["coalesce", ["get", "name:en"], ["get", "name"]]
HAS_NAME = ["any", ["has", "name:en"], ["has", "name"]]


def _hex_to_rgb(c: str) -> tuple[int, int, int]:
    s = c.lstrip("#")
    if len(s) == 8:
        s = s[2:]
    return int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16)


def mix(a: str, b: str, t: float) -> str:
    """Linearly interpolate between two #RRGGBB colors."""
    ra, ga, ba = _hex_to_rgb(a)
    rb, gb, bb = _hex_to_rgb(b)
    r = round(ra + (rb - ra) * t)
    g = round(ga + (gb - ga) * t)
    bl = round(ba + (bb - ba) * t)
    return f"#{r:02X}{g:02X}{bl:02X}"


def width(stops):
    return ["interpolate", ["exponential", 1.5], ["zoom"], *[v for s in stops for v in s]]


def line(id_, filter_, color, stops, minzoom=0, dash=None, cap="round", opacity=None, source_layer="transportation"):
    layer = {
        "id": id_, "type": "line", "source": "openmaptiles", "source-layer": source_layer,
        "minzoom": minzoom, "filter": filter_,
        "layout": {"line-cap": cap, "line-join": "round"},
        "paint": {"line-color": color, "line-width": width(stops)},
    }
    if dash:
        layer["paint"]["line-dasharray"] = dash
        layer["layout"]["line-cap"] = "butt"
    if opacity is not None:
        layer["paint"]["line-opacity"] = opacity
    return layer


def style(theme: dict, m: dict | None = None, variant: str | None = None) -> dict:
    m = m or theme["map"]
    land = m["land"]
    park = m["park"]
    water = m["water"]
    building = m["building"]
    minor_c = m["roadMinor"]
    major_c = m["roadMajor"]
    high_c = m["highway"]
    casing_c = m["highwayCasing"]
    lbl_c = m["label"]
    halo_c = m["labelHalo"]

    # Subtle derived tints so every world and its day/night variant stay cohesive with no hardcoded theme ids.
    landuse_res = mix(land, building, 0.35)
    landuse_comm = mix(land, major_c, 0.16)
    landuse_ind = mix(land, casing_c, 0.12)
    landuse_civic = mix(land, park, 0.38)
    building_line = mix(building, casing_c, 0.28)
    aeroway_fill = mix(land, major_c, 0.24)
    aeroway_runway = mix(land, high_c, 0.45)
    water_lbl = mix(lbl_c, water, 0.28)
    poi_lbl = mix(lbl_c, land, 0.12)
    poi_dot = mix(m["route"], lbl_c, 0.55)
    minor_lbl = mix(lbl_c, land, 0.18)
    state_lbl = mix(lbl_c, land, 0.24)
    boundary_country = mix(lbl_c, land, 0.32)
    boundary_state = mix(lbl_c, land, 0.52)
    rail_c = mix(major_c, land, 0.25)

    is_tunnel = ["==", ["get", "brunnel"], "tunnel"]
    not_tunnel = ["!=", ["get", "brunnel"], "tunnel"]
    is_bridge = ["==", ["get", "brunnel"], "bridge"]
    cls_minor = ["match", ["get", "class"], ["minor", "service", "track"], True, False]
    cls_major = ["match", ["get", "class"], ["primary", "secondary", "tertiary"], True, False]
    cls_secondary = ["match", ["get", "class"], ["secondary", "tertiary"], True, False]
    cls_primary = ["match", ["get", "class"], ["primary"], True, False]
    cls_high = ["match", ["get", "class"], ["motorway", "trunk"], True, False]
    cls_path = ["match", ["get", "class"], ["path"], True, False]
    cls_rail = ["match", ["get", "class"], ["rail"], True, False]
    cls_transit = ["match", ["get", "class"], ["transit"], True, False]
    cls_ferry = ["match", ["get", "class"], ["ferry"], True, False]

    base_halo = {"text-halo-color": halo_c, "text-halo-width": 1.4, "text-halo-blur": 0.4}
    label = {"text-color": lbl_c, **base_halo}

    layers = [
        # --- Base land, landuse, parks, water ---
        {"id": "background", "type": "background", "paint": {"background-color": land}},
        {"id": "landcover-farmland", "type": "fill", "source": "openmaptiles", "source-layer": "landcover",
         "minzoom": 8, "filter": ["match", ["get", "class"], ["farmland", "sand"], True, False],
         "paint": {"fill-color": mix(land, park, 0.22), "fill-opacity": 0.6}},
        {"id": "landuse-residential", "type": "fill", "source": "openmaptiles", "source-layer": "landuse",
         "minzoom": 10, "filter": ["match", ["get", "class"], ["residential", "suburb", "neighbourhood"], True, False],
         "paint": {"fill-color": landuse_res, "fill-opacity": 0.5}},
        {"id": "landuse-commercial", "type": "fill", "source": "openmaptiles", "source-layer": "landuse",
         "minzoom": 11, "filter": ["match", ["get", "class"], ["commercial", "retail"], True, False],
         "paint": {"fill-color": landuse_comm, "fill-opacity": 0.45}},
        {"id": "landuse-industrial", "type": "fill", "source": "openmaptiles", "source-layer": "landuse",
         "minzoom": 11, "filter": ["match", ["get", "class"], ["industrial", "railway", "quarry", "military"], True, False],
         "paint": {"fill-color": landuse_ind, "fill-opacity": 0.5}},
        {"id": "landuse-civic", "type": "fill", "source": "openmaptiles", "source-layer": "landuse",
         "minzoom": 11,
         "filter": ["match", ["get", "class"], ["hospital", "school", "university", "college", "stadium", "pitch", "playground", "cemetery", "theme_park", "zoo"], True, False],
         "paint": {"fill-color": landuse_civic, "fill-opacity": 0.55}},
        {"id": "park", "type": "fill", "source": "openmaptiles", "source-layer": "park",
         "paint": {"fill-color": park, "fill-opacity": 0.85}},
        {"id": "landcover-wood", "type": "fill", "source": "openmaptiles", "source-layer": "landcover",
         "filter": ["match", ["get", "class"], ["wood", "grass", "wetland"], True, False],
         "paint": {"fill-color": park, "fill-opacity": 0.65}},
        {"id": "aeroway-area", "type": "fill", "source": "openmaptiles", "source-layer": "aeroway",
         "minzoom": 10, "filter": ["match", ["get", "class"], ["apron", "aerodrome"], True, False],
         "paint": {"fill-color": aeroway_fill, "fill-opacity": 0.7}},
        {"id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water",
         "filter": not_tunnel, "paint": {"fill-color": water}},
        {"id": "waterway", "type": "line", "source": "openmaptiles", "source-layer": "waterway",
         "minzoom": 7, "filter": not_tunnel,
         "paint": {"line-color": water, "line-width": width([[7, 0.5], [12, 1.4], [16, 4.5]])}},
        {"id": "aeroway-runway", "type": "line", "source": "openmaptiles", "source-layer": "aeroway",
         "minzoom": 10, "filter": ["==", ["get", "class"], "runway"],
         "layout": {"line-cap": "butt"},
         "paint": {"line-color": aeroway_runway, "line-width": width([[10, 2], [14, 12], [17, 28]])}},
        {"id": "aeroway-taxiway", "type": "line", "source": "openmaptiles", "source-layer": "aeroway",
         "minzoom": 12, "filter": ["==", ["get", "class"], "taxiway"],
         "paint": {"line-color": aeroway_runway, "line-width": width([[12, 0.8], [15, 4]]), "line-opacity": 0.75}},

        # --- Buildings ---
        {"id": "building", "type": "fill", "source": "openmaptiles", "source-layer": "building",
         "minzoom": 13, "paint": {"fill-color": building, "fill-opacity": ["interpolate", ["linear"], ["zoom"], 13, 0.45, 14.5, 0.92]}},
        {"id": "building-outline", "type": "line", "source": "openmaptiles", "source-layer": "building",
         "minzoom": 15, "paint": {"line-color": building_line, "line-width": 0.7}},

        # --- Administrative boundaries ---
        {"id": "boundary-state", "type": "line", "source": "openmaptiles", "source-layer": "boundary",
         "minzoom": 4, "filter": ["all", ["==", ["get", "admin_level"], 4], ["!=", ["get", "maritime"], 1]],
         "paint": {"line-color": boundary_state, "line-width": width([[4, 0.7], [10, 1.5]]), "line-dasharray": [3, 2]}},
        {"id": "boundary-country", "type": "line", "source": "openmaptiles", "source-layer": "boundary",
         "minzoom": 1, "filter": ["all", ["==", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1]],
         "paint": {"line-color": boundary_country, "line-width": width([[1, 0.8], [6, 1.8], [10, 2.5]])}},

        # --- Transportation (tunnels, ferry, rail, roads, bridges) ---
        line("road-tunnel", ["all", is_tunnel, ["match", ["get", "class"], ["minor", "primary", "secondary", "tertiary", "trunk", "motorway"], True, False]],
             minor_c, [[11, 1], [15, 6], [18, 16]], minzoom=11, dash=[2, 2], opacity=0.45),
        line("ferry", cls_ferry, mix(water, lbl_c, 0.4), [[6, 0.7], [12, 1.4]], minzoom=6, dash=[3, 3], opacity=0.7),
        line("road-path", ["all", cls_path, not_tunnel], minor_c, [[13, 0.6], [18, 2.2]], minzoom=13, dash=[2, 2]),
        line("railway-casing", cls_rail, casing_c, [[9, 1.2], [14, 3.0]], minzoom=9, opacity=0.5),
        line("railway-dash", cls_rail, rail_c, [[9, 0.8], [14, 1.8]], minzoom=9, dash=[3, 3], opacity=0.8),
        line("transit-rail", cls_transit, rail_c, [[11, 0.9], [15, 2.4]], minzoom=11, dash=[2, 2], opacity=0.75),

        line("road-minor-casing", ["all", cls_minor, not_tunnel], casing_c, [[13, 2.2], [15, 6.5], [18, 17]], minzoom=13, opacity=0.55),
        line("road-minor", ["all", cls_minor, not_tunnel], minor_c, [[12, 0.7], [14, 2.8], [18, 14]], minzoom=12, dash=m.get("minorDash")),
        line("road-major-casing", ["all", cls_major, not_tunnel], casing_c, [[8, 1.2], [14, 6.5], [18, 26]], minzoom=8),
        line("road-major", ["all", cls_major, not_tunnel], major_c, [[8, 0.8], [14, 4.8], [18, 22]], minzoom=8),
        line("road-highway-casing", ["all", cls_high, not_tunnel], casing_c, [[5, 1.5], [14, 8.5], [18, 32]], minzoom=5),
        line("road-highway", ["all", cls_high, not_tunnel], high_c, [[5, 1.0], [14, 6.2], [18, 28]], minzoom=5),
        line("road-bridge-casing", ["all", is_bridge, ["match", ["get", "class"], ["minor", "primary", "secondary", "tertiary", "trunk", "motorway"], True, False]],
             casing_c, [[11, 2.0], [14, 8.8], [18, 33]], minzoom=11),
        line("road-bridge-surface", ["all", is_bridge, ["match", ["get", "class"], ["primary", "secondary", "tertiary"], True, False]],
             major_c, [[11, 1.3], [14, 4.8], [18, 22]], minzoom=11),
        line("road-bridge-highway", ["all", is_bridge, cls_high],
             high_c, [[11, 1.8], [14, 6.2], [18, 28]], minzoom=11),

        # --- Surrounding water, parks, peaks, airports, POIs ---
        {"id": "water-name-line", "type": "symbol", "source": "openmaptiles", "source-layer": "water_name",
         "minzoom": 10, "filter": ["all", HAS_NAME, ["==", ["geometry-type"], "LineString"]],
         "layout": {"symbol-placement": "line", "symbol-spacing": 320, "text-field": NAME_EXPR,
                    "text-font": FONT_REGULAR, "text-size": ["interpolate", ["linear"], ["zoom"], 10, 10, 15, 13],
                    "text-letter-spacing": 0.16, "text-max-angle": 35},
         "paint": {**base_halo, "text-color": water_lbl}},
        {"id": "water-name-point", "type": "symbol", "source": "openmaptiles", "source-layer": "water_name",
         "minzoom": 0, "filter": ["all", HAS_NAME, ["==", ["geometry-type"], "Point"]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 1, 10, 8, 13, 14, 15],
                    "text-letter-spacing": 0.18, "text-max-width": 7, "symbol-sort-key": ["coalesce", ["get", "rank"], 10]},
         "paint": {**base_halo, "text-color": water_lbl}},
        {"id": "park-name", "type": "symbol", "source": "openmaptiles", "source-layer": "park",
         "minzoom": 11, "filter": HAS_NAME,
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 11, 10, 16, 13],
                    "text-max-width": 8, "text-letter-spacing": 0.05, "text-padding": 4,
                    "symbol-sort-key": ["coalesce", ["get", "rank"], 20]},
         "paint": {**base_halo, "text-color": mix(lbl_c, park, 0.25)}},
        {"id": "mountain-peak", "type": "symbol", "source": "openmaptiles", "source-layer": "mountain_peak",
         "minzoom": 11, "filter": HAS_NAME,
         "layout": {"text-field": ["case", ["has", "ele"],
                                   ["concat", "▲ ", NAME_EXPR, "\n", ["to-string", ["get", "ele"]], " m"],
                                   ["concat", "▲ ", NAME_EXPR]],
                    "text-font": FONT_REGULAR, "text-size": 10.5, "text-max-width": 8, "text-padding": 3,
                    "symbol-sort-key": ["coalesce", ["get", "rank"], 30]},
         "paint": {**base_halo, "text-color": minor_lbl}},
        {"id": "aerodrome-label", "type": "symbol", "source": "openmaptiles", "source-layer": "aerodrome_label",
         "minzoom": 8, "filter": HAS_NAME,
         "layout": {"text-field": ["case", ["has", "iata"],
                                   ["concat", NAME_EXPR, " (", ["get", "iata"], ")"],
                                   NAME_EXPR],
                    "text-font": FONT_BOLD, "text-size": ["interpolate", ["linear"], ["zoom"], 8, 10, 14, 13],
                    "text-max-width": 9, "text-padding": 3, "symbol-sort-key": ["coalesce", ["get", "rank"], 10]},
         "paint": label},

        # --- Road shields & names (zoom-tiered) ---
        {"id": "road-name-minor", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name",
         "minzoom": 13, "filter": ["all", HAS_NAME, ["match", ["get", "class"], ["minor", "service", "track", "path"], True, False]],
         "layout": {"symbol-placement": "line", "symbol-spacing": 240, "text-rotation-alignment": "map",
                    "text-max-angle": 35, "text-padding": 2, "text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 13, 10, 18, 13.5], "text-letter-spacing": 0.04},
         "paint": {**base_halo, "text-color": minor_lbl}},
        {"id": "road-name-major", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name",
         "minzoom": 11, "filter": ["all", HAS_NAME, ["match", ["get", "class"], ["motorway", "trunk", "primary", "secondary", "tertiary"], True, False]],
         "layout": {"symbol-placement": "line", "symbol-spacing": 260, "text-rotation-alignment": "map",
                    "text-max-angle": 35, "text-padding": 2, "text-field": NAME_EXPR, "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 11, 10.5, 16, 13.5, 18, 15], "text-letter-spacing": 0.05},
         "paint": label},
        {"id": "road-ref-shield", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name",
         "minzoom": 6, "filter": ["all", ["has", "ref"], ["match", ["get", "class"], ["motorway", "trunk", "primary"], True, False]],
         "layout": {"symbol-placement": "line", "symbol-spacing": 320, "text-rotation-alignment": "viewport",
                    "text-field": ["get", "ref"], "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 6, 9, 14, 11.5], "text-padding": 6},
         "paint": {"text-color": m["route"], "text-halo-color": halo_c, "text-halo-width": 2.2}},

        # --- Points of interest (no sprites needed: subtle dot + haloed label ordered by rank) ---
        {"id": "poi-dot-major", "type": "circle", "source": "openmaptiles", "source-layer": "poi",
         "minzoom": 12, "filter": ["all", HAS_NAME, ["<=", ["coalesce", ["get", "rank"], 99], 10]],
         "paint": {"circle-radius": ["interpolate", ["linear"], ["zoom"], 12, 2.2, 16, 3.6], "circle-color": poi_dot,
                   "circle-stroke-color": halo_c, "circle-stroke-width": 1}},
        {"id": "poi-dot-mid", "type": "circle", "source": "openmaptiles", "source-layer": "poi",
         "minzoom": 14, "filter": ["all", HAS_NAME, [">", ["coalesce", ["get", "rank"], 99], 10], ["<=", ["coalesce", ["get", "rank"], 99], 25]],
         "paint": {"circle-radius": 2.4, "circle-color": poi_dot, "circle-opacity": 0.85,
                   "circle-stroke-color": halo_c, "circle-stroke-width": 0.8}},
        {"id": "poi-shop-dot", "type": "circle", "source": "openmaptiles", "source-layer": "poi",
         "minzoom": 15,
         "filter": ["all", HAS_NAME, [">", ["coalesce", ["get", "rank"], 99], 25],
                    ["match", ["get", "class"],
                     ["shop", "grocery", "cafe", "restaurant", "fast_food", "bakery", "pharmacy", "fuel", "atm", "bank",
                      "bar", "pub", "ice_cream", "hospital", "clinic", "dentist", "doctor", "veterinary", "school",
                      "college", "library", "post_office", "parking", "laundry", "hairdresser", "clothing_store", "lodging"],
                     True, False]],
         "paint": {"circle-radius": ["interpolate", ["linear"], ["zoom"], 15, 2.0, 18, 3.0],
                   "circle-color": poi_dot, "circle-opacity": 0.8,
                   "circle-stroke-color": halo_c, "circle-stroke-width": 0.7}},
        {"id": "poi-major", "type": "symbol", "source": "openmaptiles", "source-layer": "poi",
         "minzoom": 12, "filter": ["all", HAS_NAME, ["<=", ["coalesce", ["get", "rank"], 99], 10]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 12, 10, 16, 12],
                    "text-variable-anchor": ["top", "bottom", "left", "right"], "text-radial-offset": 0.55,
                    "text-max-width": 8, "text-padding": 3, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": {**base_halo, "text-color": lbl_c}},
        {"id": "poi-mid", "type": "symbol", "source": "openmaptiles", "source-layer": "poi",
         "minzoom": 14, "filter": ["all", HAS_NAME, [">", ["coalesce", ["get", "rank"], 99], 10], ["<=", ["coalesce", ["get", "rank"], 99], 25]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 14, 9.8, 17, 11.5],
                    "text-variable-anchor": ["top", "bottom", "left", "right"], "text-radial-offset": 0.5,
                    "text-max-width": 8, "text-padding": 2, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": {**base_halo, "text-color": poi_lbl}},
        # Minimal shop, cafe, restaurant and service labels at street zoom (disjoint from poi-major/mid/minor).
        {"id": "poi-shop", "type": "symbol", "source": "openmaptiles", "source-layer": "poi",
         "minzoom": 15,
         "filter": ["all", HAS_NAME, [">", ["coalesce", ["get", "rank"], 99], 25],
                    ["match", ["get", "class"],
                     ["shop", "grocery", "cafe", "restaurant", "fast_food", "bakery", "pharmacy", "fuel", "atm", "bank",
                      "bar", "pub", "ice_cream", "hospital", "clinic", "dentist", "doctor", "veterinary", "school",
                      "college", "library", "post_office", "parking", "laundry", "hairdresser", "clothing_store", "lodging"],
                     True, False]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 15, 9.2, 18, 11.0],
                    "text-variable-anchor": ["top", "bottom", "left", "right"], "text-radial-offset": 0.42,
                    "text-max-width": 7, "text-padding": 1, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": {**base_halo, "text-color": poi_lbl, "text-halo-width": 1.2}},
        {"id": "poi-minor", "type": "symbol", "source": "openmaptiles", "source-layer": "poi",
         "minzoom": 14.5,
         "filter": ["all", HAS_NAME, [">", ["coalesce", ["get", "rank"], 99], 25],
                    ["!", ["match", ["get", "class"],
                           ["shop", "grocery", "cafe", "restaurant", "fast_food", "bakery", "pharmacy", "fuel", "atm", "bank",
                            "bar", "pub", "ice_cream", "hospital", "clinic", "dentist", "doctor", "veterinary", "school",
                            "college", "library", "post_office", "parking", "laundry", "hairdresser", "clothing_store", "lodging"],
                           True, False]]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 14.5, 9.2, 18, 10.8],
                    "text-variable-anchor": ["top", "bottom", "left", "right"], "text-radial-offset": 0.42,
                    "text-max-width": 7, "text-padding": 1, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": {**base_halo, "text-color": minor_lbl, "text-halo-width": 1.2}},
        {"id": "housenumber", "type": "symbol", "source": "openmaptiles", "source-layer": "housenumber",
         "minzoom": 16, "filter": ["has", "housenumber"],
         "layout": {"text-field": ["get", "housenumber"], "text-font": FONT_REGULAR, "text-size": 9.5, "text-padding": 2},
         "paint": {**base_halo, "text-color": minor_lbl}},

        # --- Place hierarchy (continent -> country -> state -> city -> town -> suburb -> village -> neighbourhood) ---
        {"id": "place-neighbourhood", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 12, "maxzoom": 19,
         "filter": ["all", HAS_NAME, ["match", ["get", "class"], ["neighbourhood", "hamlet", "locality", "isolated_dwelling"], True, False]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 12, 10, 16, 12.5],
                    "text-transform": "uppercase", "text-letter-spacing": 0.09, "text-max-width": 8,
                    "text-padding": 2, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": {**base_halo, "text-color": minor_lbl}},
        {"id": "place-village", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 10, "maxzoom": 17,
         "filter": ["all", HAS_NAME, ["==", ["get", "class"], "village"]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 10, 10.5, 14, 13],
                    "text-max-width": 8, "text-padding": 3, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": label},
        {"id": "place-suburb", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 10, "maxzoom": 17,
         "filter": ["all", HAS_NAME, ["match", ["get", "class"], ["suburb", "quarter"], True, False]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 10, 10.5, 13, 12.5, 16, 14],
                    "text-transform": "uppercase", "text-letter-spacing": 0.12, "text-max-width": 8,
                    "text-padding": 3, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": label},
        {"id": "place-island", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 9, "filter": ["all", HAS_NAME, ["==", ["get", "class"], "island"]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 9, 10.5, 14, 13],
                    "text-letter-spacing": 0.08, "text-max-width": 7, "symbol-sort-key": ["coalesce", ["get", "rank"], 50]},
         "paint": {**base_halo, "text-color": water_lbl}},
        {"id": "place-town", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 7, "maxzoom": 16,
         "filter": ["all", HAS_NAME, ["==", ["get", "class"], "town"]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 7, 10, 12, 14, 15, 16],
                    "text-letter-spacing": 0.04, "text-max-width": 8, "text-padding": 3,
                    "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": label},
        {"id": "place-city-top", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 3, "maxzoom": 6,
         "filter": ["all", HAS_NAME, ["==", ["get", "class"], "city"], ["<=", ["coalesce", ["get", "rank"], 99], 4]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 3, 10, 6, 13.5],
                    "text-letter-spacing": 0.05, "text-max-width": 8, "text-padding": 4,
                    "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": label},
        {"id": "place-city-mid", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 5, "maxzoom": 6,
         "filter": ["all", HAS_NAME, ["==", ["get", "class"], "city"], [">", ["coalesce", ["get", "rank"], 99], 4], ["<=", ["coalesce", ["get", "rank"], 99], 8]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 5, 10.5, 6, 12.5],
                    "text-letter-spacing": 0.05, "text-max-width": 8, "text-padding": 3,
                    "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": label},
        {"id": "place-city", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 6, "maxzoom": 15,
         "filter": ["all", HAS_NAME, ["==", ["get", "class"], "city"]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 6, 12.5, 10, 16.5, 14, 21],
                    "text-letter-spacing": 0.06, "text-max-width": 8, "text-padding": 4,
                    "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
         "paint": label},
        {"id": "place-state", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 4, "maxzoom": 10,
         "filter": ["all", HAS_NAME, ["match", ["get", "class"], ["state", "province"], True, False]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_REGULAR,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 4, 9.5, 8, 12.5],
                    "text-transform": "uppercase", "text-letter-spacing": 0.14, "text-max-width": 8,
                    "text-padding": 5, "symbol-sort-key": ["coalesce", ["get", "rank"], 50]},
         "paint": {**base_halo, "text-color": state_lbl}},
        {"id": "place-country", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 1, "maxzoom": 9,
         "filter": ["all", HAS_NAME, ["==", ["get", "class"], "country"]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_BOLD,
                    "text-size": ["interpolate", ["linear"], ["zoom"], 1, 9.5, 4, 13, 8, 16],
                    "text-transform": "uppercase", "text-letter-spacing": 0.16, "text-max-width": 8,
                    "text-padding": 6, "symbol-sort-key": ["coalesce", ["get", "rank"], 50]},
         "paint": label},
        {"id": "place-continent", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
         "minzoom": 0, "maxzoom": 3,
         "filter": ["all", HAS_NAME, ["==", ["get", "class"], "continent"]],
         "layout": {"text-field": NAME_EXPR, "text-font": FONT_BOLD, "text-size": 13,
                    "text-transform": "uppercase", "text-letter-spacing": 0.22, "text-max-width": 7},
         "paint": {**base_halo, "text-color": state_lbl}},
    ]

    meta = {"generated-by": "tools/themegen/generate.py", "theme": theme["id"]}
    if variant:
        meta["variant"] = variant
    return {
        "version": 8,
        "name": f"Waypoint {theme['name']}" + (f" ({variant})" if variant else ""),
        "metadata": meta,
        "sources": {"openmaptiles": {"type": "vector", "url": TILES}},
        "glyphs": GLYPHS,
        "layers": layers,
    }


def outputs_for(theme: dict, folder: pathlib.Path) -> list[tuple[pathlib.Path, dict]]:
    out = [(folder / theme.get("style", "style.json"), style(theme))]
    variants = theme.get("variants") or {}
    map_variants = theme.get("mapVariants") or {}
    for name in ("day", "night"):
        filename = variants.get(name)
        if filename:
            out.append((folder / filename, style(theme, map_variants.get(name), variant=name)))
    return out


def main() -> None:
    check = "--check" in sys.argv
    stale = []
    manifests = [m for d in THEMES_DIRS if d.is_dir() for m in sorted(d.glob("*/theme.json"))]
    for manifest in manifests:
        theme = json.loads(manifest.read_text(encoding="utf-8"))
        for out, doc in outputs_for(theme, manifest.parent):
            text = json.dumps(doc, indent=1) + "\n"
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
