"""Generate every world's MapLibre styles (day/night) and sprite sheets from its theme.json (SPEC.md §5).

Usage:  python tools/themegen/generate.py            writes style*.json and sprites (needs: pip install resvg-py pillow)
        python tools/themegen/generate.py --check    fails if a generated file is out of date (no extra packages)

Styles target the OpenMapTiles schema served by OpenFreeMap. The route line, traffic, downloaded places and the player
arrow are drawn at runtime by the app (core/map MapOverlays).
"""
from __future__ import annotations

import json
import pathlib
import sys

import categories as cat
import sprites
from sprites import is_dark, legible, mix

ROOT = pathlib.Path(__file__).resolve().parents[2]
BUILT_IN = ROOT / "app" / "src" / "main" / "assets" / "themes"
PACKS = ROOT / "packs" / "themes"
# Tiles by fixed address. The TileJSON names a new weekly address every time, which would orphan downloaded areas and the
# tile cache; the server answers any version name with the current map.
TILES = {"type": "vector", "tiles": ["https://tiles.openfreemap.org/planet/latest/{z}/{x}/{y}.pbf"], "minzoom": 0, "maxzoom": 14,
         "attribution": '<a href="https://openfreemap.org">OpenFreeMap</a> <a href="https://www.openmaptiles.org/">© OpenMapTiles</a> '
                        'Data from <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'}
# What "download this area" fetches: the map engine's downloader only reads styles over HTTPS, not from inside the app.
# Apps before 0.1.35 read offline-style.json, which stays as it was: they cannot fetch the extra buildings.
OFFLINE_OLD = pathlib.Path(__file__).resolve().parent / "offline-style.json"
OFFLINE = pathlib.Path(__file__).resolve().parent / "offline-style-2.json"
GLYPHS = "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf"
# Mapzen terrain tiles, AWS Open Data (free, no key): hill shading.
TERRAIN = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
TERRAIN_SOURCE = {"type": "raster-dem", "tiles": [TERRAIN], "encoding": "terrarium", "tileSize": 256, "maxzoom": 11,
                  "attribution": "Terrain: Mapzen, AWS Open Data"}
# Buildings OpenStreetMap does not have (SPEC.md §5.3). The app answers this address itself: from the phone, or out of a
# release file. "invalid" is never a real host, so nothing else can.
MORE_BUILDINGS = {"type": "vector", "tiles": ["https://buildings.waypoint.invalid/{z}/{x}/{y}.pbf"], "minzoom": 14, "maxzoom": 14,
                  "attribution": "Google Open Buildings, Microsoft, Overture Maps Foundation"}
MORE_HEIGHT = 6  # metres: a house of two floors; their real height is not known
READ = 6  # least contrast between a name on the map and its outline
REGULAR, BOLD, ITALIC = ["Noto Sans Regular"], ["Noto Sans Bold"], ["Noto Sans Italic"]

NAME = ["coalesce", ["get", "name:en"], ["get", "name:latin"], ["get", "name"]]
HAS_NAME = ["any", ["has", "name:en"], ["has", "name:latin"], ["has", "name"]]
Z = ["zoom"]


def zoom(*stops, base=1.0):
    curve = ["linear"] if base == 1.0 else ["exponential", base]
    return ["interpolate", curve, Z, *[v for s in stops for v in s]]


def is_in(prop, *values):
    return ["match", ["get", prop], list(values), True, False]


def style(theme: dict, m: dict | None = None, variant: str | None = None, sprite: str | None = None) -> dict:
    m = m or theme["map"]
    dark = is_dark(m)
    land, park, water, building = m["land"], m["park"], m["water"], m["building"]
    minor, major, high, high_casing = m["roadMinor"], m["roadMajor"], m["highway"], m["highwayCasing"]
    ink, halo = m["label"], m["labelHalo"]
    # Shades move away from the land: darker by day, lighter by night.
    away = "#FFFFFF" if dark else "#000000"
    shade = "#000000"
    contour = mix(land, shade, 0.42 if dark else 0.16)

    primary = mix(high, major, 0.55)
    tertiary = mix(major, minor, 0.5)
    service = mix(minor, land, 0.35)
    fam = {f: sprites.family_color(f, m) for f in cat.FAMILIES}
    ink = legible(ink, halo, 9)
    text = {f: legible(mix(c, ink, 0.34), halo, READ) for f, c in fam.items()}
    water_ink = legible(mix(mix(water, away, 0.55), ink, 0.35), halo, READ)

    # A solid outline, not a soft one: names stay readable wherever they fall, on a bright road as on dark ground.
    halo_paint = {"text-halo-color": halo, "text-halo-width": 1.8, "text-halo-blur": 0}

    def fill(id_, layer, color, flt=None, minz=0, opacity=1.0, **paint):
        d = {"id": id_, "type": "fill", "source": "omt", "source-layer": layer, "minzoom": minz,
             "paint": {"fill-color": color, "fill-opacity": opacity, **paint}}
        if flt:
            d["filter"] = flt
        return d

    def line(id_, flt, color, width, minz=0, layer="transportation", cap="round", dash=None, opacity=None, gap=None, offset=None):
        d = {"id": id_, "type": "line", "source": "omt", "source-layer": layer, "minzoom": minz, "filter": flt,
             "layout": {"line-cap": "butt" if dash else cap, "line-join": "round"},
             "paint": {"line-color": color, "line-width": zoom(*width, base=1.5)}}
        for key, v in (("line-dasharray", dash), ("line-opacity", opacity), ("line-gap-width", gap), ("line-offset", offset)):
            if v is not None:
                d["paint"][key] = v
        return d

    def label(id_, layer, flt, size, color, font=REGULAR, minz=0, maxz=24, sort=None, paint=None, **layout):
        d = {"id": id_, "type": "symbol", "source": "omt", "source-layer": layer, "minzoom": minz, "maxzoom": maxz,
             "filter": ["all", HAS_NAME, flt] if flt else HAS_NAME,
             "layout": {"text-field": NAME, "text-font": font, "text-size": size, "text-max-width": 8, "text-padding": 3, **layout},
             "paint": {"text-color": legible(color, halo, READ), **halo_paint, **(paint or {})}}
        if sort is not None:
            d["layout"]["symbol-sort-key"] = sort
        return d

    rank = ["coalesce", ["get", "rank"], 99]
    layers: list[dict] = [{"id": "background", "type": "background", "paint": {"background-color": land}}]

    # --- Ground: what covers the land -------------------------------------------------------------------------------
    built = mix(land, building, 0.45)
    # Rivers and lakes that dry up between monsoons.
    seasonal = ["==", ["get", "intermittent"], 1]
    layers += [
        fill("land-residential", "landuse", built, is_in("class", "residential", "suburb", "neighbourhood", "quarter"), 6,
             zoom((6, 0.35), (11, 0.7), (15, 0.35))),
        fill("land-farm", "landcover", mix(land, park, 0.28), is_in("class", "farmland"), 7, 0.55),
        fill("land-sand", "landcover", mix(land, "#E8C77A", 0.35 if not dark else 0.14), is_in("class", "sand", "rock"), 7, 0.8),
        fill("land-ice", "landcover", mix(land, "#FFFFFF", 0.75 if not dark else 0.25), is_in("class", "ice"), 0, 0.9),
        fill("land-grass", "landcover", mix(land, park, 0.72), is_in("class", "grass", "wetland"), 7, 0.85),
        fill("land-wood", "landcover", mix(park, shade, 0.05), is_in("class", "wood"), 5, zoom((5, 0.45), (12, 0.85))),
        fill("land-commercial", "landuse", mix(land, fam["food"], 0.05 if dark else 0.09), is_in("class", "commercial", "retail"), 12, 0.7),
        fill("land-industrial", "landuse", mix(land, fam["service"], 0.10), is_in("class", "industrial", "railway", "quarry", "garages"), 10, 0.8),
        fill("land-military", "landuse", mix(land, fam["health"], 0.08), is_in("class", "military"), 10, 0.8),
        fill("land-education", "landuse", mix(land, fam["edu"], 0.13), is_in("class", "school", "university", "college", "kindergarten", "library"), 12, 0.8),
        fill("land-hospital", "landuse", mix(land, fam["health"], 0.13), is_in("class", "hospital"), 12, 0.85),
        fill("land-cemetery", "landuse", mix(land, park, 0.55), is_in("class", "cemetery"), 11, 0.9),
        fill("park", "park", park, None, 6, 0.8),
        fill("land-park", "landcover", park, is_in("subclass", "park", "garden", "golf_course", "recreation_ground", "village_green"), 9, 0.95),
        line("park-edge", ["has", "class"], mix(park, shade if not dark else away, 0.14), [(12, 0.5), (17, 1.4)], 12, "park", opacity=0.7),
        fill("land-pitch", "landuse", mix(park, away if dark else "#FFFFFF", 0.12), is_in("class", "pitch", "playground", "stadium", "track", "theme_park", "zoo"), 14, 0.9),
        {"id": "hills", "type": "hillshade", "source": "terrain", "maxzoom": 16,
         "paint": {"hillshade-exaggeration": zoom((4, 0.5), (10, 0.38), (14, 0.22), (16, 0.0)),
                   "hillshade-shadow-color": mix(land, "#000000", 0.6), "hillshade-accent-color": mix(land, "#000000", 0.35),
                   "hillshade-highlight-color": mix(land, "#FFFFFF", 0.35 if dark else 0.8)}},
        fill("water", "water", water, ["all", ["!=", ["get", "brunnel"], "tunnel"], ["!", seasonal]]),
        fill("water-seasonal", "water", mix(land, water, 0.42), ["all", ["!=", ["get", "brunnel"], "tunnel"], seasonal], 8),
        line("water-edge", ["all", ["!=", ["get", "brunnel"], "tunnel"], ["!", seasonal]], mix(water, shade if not dark else away, 0.16), [(8, 0.4), (16, 1.6)], 8, "water"),
        line("waterway", ["all", ["!=", ["get", "brunnel"], "tunnel"], ["!", seasonal], is_in("class", "river", "canal")], water, [(6, 0.6), (12, 2.2), (17, 14)], 6, "waterway"),
        line("waterway-small", ["all", ["!=", ["get", "brunnel"], "tunnel"], ["!", seasonal], is_in("class", "stream", "drain", "ditch")], water, [(12, 0.5), (17, 3.5)], 12, "waterway"),
        line("waterway-seasonal", ["all", ["!=", ["get", "brunnel"], "tunnel"], seasonal], mix(land, water, 0.7), [(9, 0.5), (12, 1.2), (17, 5)], 9, "waterway", "butt", dash=[3, 2]),
        fill("aeroway", "aeroway", mix(land, fam["transit"], 0.10), is_in("class", "aerodrome", "apron", "heliport"), 10, 0.9),
        line("runway", is_in("class", "runway"), mix(land, away, 0.30 if dark else 0.0) if dark else "#FFFFFF", [(10, 1.6), (14, 14), (17, 46)], 10, "aeroway", "butt"),
        line("taxiway", is_in("class", "taxiway"), mix(land, away, 0.2) if dark else "#FFFFFF", [(12, 0.8), (15, 5), (18, 16)], 12, "aeroway"),
    ]

    # --- Buildings: flat when zoomed out, solid blocks at street level -----------------------------------------------
    roof = ["interpolate", ["linear"], ["coalesce", ["get", "render_height"], 5], 0, building, 60, mix(building, away, 0.10), 200, mix(building, away, 0.22)]
    flat = fill("building", "building", building, None, 13, zoom((13, 0.0), (14, 0.75), (15.2, 1.0)))
    flat["paint"]["fill-outline-color"] = mix(building, shade if not dark else away, 0.13)
    more = json.loads(json.dumps(flat))
    more.update({"id": "building-more", "source": "buildings", "minzoom": 14})
    more["paint"]["fill-opacity"] = zoom((14, 0.0), (14.4, 0.75), (15.2, 1.0))
    layers += [more, flat]

    # --- Roads -------------------------------------------------------------------------------------------------------
    tunnel, bridge = ["==", ["get", "brunnel"], "tunnel"], ["==", ["get", "brunnel"], "bridge"]
    ground = ["all", ["!=", ["get", "brunnel"], "tunnel"], ["!=", ["get", "brunnel"], "bridge"]]
    ramp = ["==", ["get", "ramp"], 1]
    # id, filter, colour, casing, width stops, first zoom
    dash = m.get("minorDash")
    kinds = [
        ("service", is_in("class", "service", "track"), service, mix(service, contour, 0.5), [(14, 0.8), (16, 3.2), (18, 8.5), (20, 20)], 14.2),
        ("minor", is_in("class", "minor", "busway"), minor, mix(minor, contour, 0.62), [(12, 0.5), (13.5, 1.5), (15, 4.4), (16, 7.6), (18, 21), (20, 48)], 12),
        ("ramp", ["all", is_in("class", "motorway", "trunk", "primary", "secondary", "tertiary"), ramp], primary, mix(primary, high_casing, 0.55),
         [(11, 0.6), (13, 1.8), (15, 4.6), (16, 7.6), (18, 20), (20, 44)], 11.5),
        ("tertiary", ["all", is_in("class", "tertiary"), ["!", ramp]], tertiary, mix(tertiary, contour, 0.68), [(10, 0.5), (12, 1.5), (14, 4.4), (16, 11), (18, 28), (20, 62)], 10.5),
        ("secondary", ["all", is_in("class", "secondary"), ["!", ramp]], major, mix(major, contour, 0.7), [(8.5, 0.5), (11, 1.6), (14, 5.6), (16, 13), (18, 31), (20, 68)], 8.5),
        ("primary", ["all", is_in("class", "primary"), ["!", ramp]], primary, mix(primary, high_casing, 0.6), [(7, 0.6), (11, 2.0), (14, 6.4), (16, 14.5), (18, 34), (20, 74)], 7),
        ("highway", ["all", is_in("class", "motorway", "trunk"), ["!", ramp], ["any", [">=", Z, 6], ["==", ["get", "class"], "motorway"]]],
         high, high_casing, [(5, 0.5), (7, 0.9), (9, 2.0), (12, 3.6), (14, 7.6), (16, 16.5), (18, 37), (20, 80)], 5),
    ]

    def cased(width):
        return [(z, w + (0.7 if w < 1.6 else 1.6 if w < 9 else 2.2)) for z, w in width]

    drivable = is_in("class", "minor", "busway", "service", "tertiary", "secondary", "primary", "trunk", "motorway")
    layers += [
        line("tunnel-casing", ["all", tunnel, drivable], mix(land, contour, 0.8), [(12, 1.6), (15, 7), (18, 24)], 12, dash=[1.2, 0.8]),
        line("tunnel", ["all", tunnel, drivable], mix(land, minor, 0.45), [(12, 1.0), (15, 5.6), (18, 21)], 12, cap="butt"),
        line("ferry", is_in("class", "ferry"), mix(water, away, 0.4), [(6, 0.7), (14, 1.4)], 6, dash=[4, 3]),
        fill("pedestrian", "transportation", mix(minor, land, 0.45), ["all", ["==", ["geometry-type"], "Polygon"], is_in("class", "path", "minor", "service")], 14, 0.8),
        fill("pier", "transportation", mix(land, minor, 0.5), ["all", ["==", ["geometry-type"], "Polygon"], is_in("class", "pier")], 13),
        line("pier-line", ["all", ["==", ["geometry-type"], "LineString"], is_in("class", "pier")], mix(land, minor, 0.5), [(13, 0.8), (18, 7)], 13, cap="butt"),
        line("path-casing", ["all", is_in("class", "path"), ["==", ["geometry-type"], "LineString"], ["!=", ["get", "brunnel"], "tunnel"]], land, [(15, 1.6), (18, 5)], 15.2, opacity=0.7),
        line("path", ["all", is_in("class", "path"), ["==", ["geometry-type"], "LineString"], ["!=", ["get", "brunnel"], "tunnel"]],
             mix(minor, contour, 0.75) if not dark else mix(minor, away, 0.12), [(14.5, 0.6), (18, 2.4)], 14.8, dash=[2, 1.4]),
    ]
    for id_, flt, _, casing, width, minz in kinds:
        layers.append(line(f"road-{id_}-casing", ["all", ground, flt], casing, cased(width), max(minz, 6), cap="butt" if id_ == "service" else "round"))
    for id_, flt, color, _, width, minz in kinds:
        layers.append(line(f"road-{id_}", ["all", ground, flt], color, width, minz, dash=dash if id_ == "minor" else None))
    # What a road is like: a broken line down the middle of unpaved ones, private ones fade into the ground.
    layers += [
        line("road-unpaved", ["all", ground, ["==", ["get", "surface"], "unpaved"], is_in("class", "minor", "service", "track", "tertiary", "secondary", "primary")],
             mix(contour, "#A9794A", 0.5), [(14, 0.7), (16, 1.6), (18, 3.2)], 14, cap="butt", dash=[3, 3], opacity=0.75),
        line("road-private", ["all", ground, ["==", ["get", "access"], "no"], is_in("class", "minor", "service", "track")], land, [(15, 3.6), (16, 6.4), (18, 17)], 15, cap="butt", opacity=0.45),
    ]
    rail = mix(ink, land, 0.52)
    main_track = ["all", is_in("class", "rail"), ["!", ["has", "service"]], ["!=", ["get", "brunnel"], "tunnel"]]
    metro = ["all", is_in("class", "transit"), ["!", ["has", "service"]]]
    layers += [
        line("rail-yard", ["all", is_in("class", "rail", "transit"), ["has", "service"], ["!=", ["get", "brunnel"], "tunnel"]], rail, [(14.5, 0.4), (18, 1.4)], 14.8, opacity=0.4),
        line("rail", main_track, rail, [(8, 0.6), (13, 0.7), (16, 1.6), (18, 2.6)], 8, opacity=0.7),
        line("rail-ties", main_track, rail, [(15.4, 3), (17, 6), (19, 10)], 15.4, dash=[0.16, 1.8], opacity=0.55),
        line("cable-car", is_in("class", "aerialway"), rail, [(12, 0.8), (17, 1.8)], 12, dash=[6, 2], opacity=0.8),
        line("metro-tunnel", ["all", metro, tunnel], fam["transit"], [(11, 0.9), (16, 2.4)], 11, dash=[3, 2], opacity=0.45),
        line("metro", ["all", metro, ["!=", ["get", "brunnel"], "tunnel"]], fam["transit"], [(11, 1.0), (16, 2.8)], 11, opacity=0.7),
    ]
    for id_, flt, color, casing, width, minz in kinds:
        z = max(minz, 11)
        layers.append(line(f"bridge-{id_}-casing", ["all", bridge, flt], mix(casing, shade, 0.22), [(a, b + 1.2) for a, b in cased(width)], z, cap="butt"))
        layers.append(line(f"bridge-{id_}", ["all", bridge, flt], color, width, z))
    layers.append({"id": "oneway", "type": "symbol", "source": "omt", "source-layer": "transportation", "minzoom": 16,
                   "filter": ["all", is_in("oneway", 1, -1), drivable],
                   "layout": {"symbol-placement": "line", "symbol-spacing": 130, "icon-image": "oneway", "icon-size": zoom((16, 0.7), (18, 1.1)),
                              "icon-rotate": ["case", ["==", ["get", "oneway"], -1], 180, 0], "icon-rotation-alignment": "map", "icon-padding": 2,
                              "icon-allow-overlap": True, "icon-ignore-placement": True},
                   "paint": {"icon-opacity": 0.75}})

    # --- Borders ----------------------------------------------------------------------------------------------------
    def border(id_, level, color, width, minz, dash_):
        return line(id_, ["all", ["==", ["get", "admin_level"], level], ["!=", ["get", "maritime"], 1]], color, width, minz, "boundary", dash=dash_)

    layers += [
        border("border-state", 4, mix(ink, land, 0.55), [(4, 0.6), (10, 1.4)], 4, [3, 2]),
        border("border-country", 2, mix(ink, land, 0.32), [(1, 0.8), (6, 1.6), (10, 2.6)], 1, None),
        {"id": "building-more-3d", "type": "fill-extrusion", "source": "buildings", "source-layer": "building", "minzoom": 15,
         "paint": {"fill-extrusion-color": building, "fill-extrusion-opacity": zoom((15, 0.0), (15.8, 0.82 if not dark else 0.88)),
                   "fill-extrusion-height": zoom((15, 0), (16, MORE_HEIGHT)), "fill-extrusion-vertical-gradient": True}},
        {"id": "building-3d", "type": "fill-extrusion", "source": "omt", "source-layer": "building", "minzoom": 15,
         "filter": ["!", ["has", "hide_3d"]],
         "paint": {"fill-extrusion-color": roof, "fill-extrusion-opacity": zoom((15, 0.0), (15.8, 0.82 if not dark else 0.88)),
                   "fill-extrusion-height": zoom((15, 0), (16, ["coalesce", ["get", "render_height"], 5])),
                   "fill-extrusion-base": zoom((15, 0), (16, ["coalesce", ["get", "render_min_height"], 0])),
                   "fill-extrusion-vertical-gradient": True}},
    ]

    # --- Labels. Later layers win when two labels collide, so the least important come first. -------------------------
    icon = cat.match_icon("")
    fam_text = cat.match_by_icon({i: text[cat.family(i)] for i in cat.ICONS}, ink)
    shown = ["all", HAS_NAME, ["!=", icon, ""], ["!", is_in("class", *cat.HIDDEN_CLASSES)]]
    # Each icon has its own first zoom; crowded places (high rank) wait longer.
    first = ["match", icon, *cat.match_by_icon({i: d["z"] for i, d in cat.ICONS.items()}, 17)]

    def poi(id_, minz, extra, size, icon_size, font=REGULAR, pad=2):
        return {"id": id_, "type": "symbol", "source": "omt", "source-layer": "poi", "minzoom": minz, "filter": [*shown, *extra],
                "layout": {"icon-image": icon, "icon-size": icon_size, "text-field": NAME, "text-font": font, "text-size": size,
                           "text-variable-anchor": ["left", "right", "top", "bottom"], "text-radial-offset": 1.12, "text-justify": "auto",
                           "text-max-width": 8.5, "text-line-height": 1.1, "text-optional": True, "icon-padding": pad, "text-padding": pad,
                           "symbol-sort-key": ["+", rank, ["*", first, 6]]},
                "paint": {"text-color": ["match", icon, *fam_text], **halo_paint}}

    # Filled by the app: places from the downloaded database (below the base map's own), and search results (above all).
    by_icon = ["match", ["get", "icon"], *cat.match_by_icon({i: text[cat.family(i)] for i in cat.all_icons()}, ink)]

    def app_places(id_, source, size, icon_size, font, pad, **layout):
        d = poi(id_, 14, [], size, icon_size, font, pad)
        del d["source-layer"], d["filter"]
        d.update(source=source, minzoom=0)
        d["layout"].update({"icon-image": ["get", "icon"], "text-field": ["get", "name"], "symbol-sort-key": ["-", 0, ["get", "rank"]], **layout})
        d["paint"]["text-color"] = by_icon
        return d

    major_poi = [i for i, d in cat.ICONS.items() if d["z"] <= 14.5]
    big = ["match", icon, major_poi, True, False]
    layers += [
        {"id": "housenumber", "type": "symbol", "source": "omt", "source-layer": "housenumber", "minzoom": 16.6,
         "layout": {"text-field": ["get", "housenumber"], "text-font": REGULAR, "text-size": 10, "text-padding": 4},
         "paint": {"text-color": legible(mix(ink, building, 0.4), building, READ), "text-halo-color": building, "text-halo-width": 1}},
        label("aeroway-ref", "aeroway", ["all", ["has", "ref"], is_in("class", "runway", "taxiway")], zoom((13, 9), (17, 13)), mix(ink, land, 0.25), BOLD, 13.5,
              **{"text-field": ["get", "ref"], "symbol-placement": "line", "symbol-spacing": 260, "text-max-width": 99}),
        app_places("poi-places", "places", zoom((15, 10.5), (18, 11.5)), zoom((15, 0.64), (17, 0.76), (19, 1.0)), REGULAR, 2),
        # Everything, street level.
        poi("poi-all", 17, [["!", big]], 11.5, zoom((17, 0.78), (19, 1.0)), pad=1),
        # One step out: only what has earned its zoom, thinned by local rank.
        poi("poi-street", 15, [["!", big], ["<=", first, 16.5], ["<=", rank, ["step", Z, 30, 16, 150]]], 11, zoom((15, 0.68), (17, 0.78)), pad=4),
        label("road-name-small", "transportation_name", is_in("class", "minor", "service", "track", "path"), zoom((15, 11), (18, 13.5)), mix(ink, land, 0.12),
              minz=15, paint={"text-halo-width": 2.3}, **{"symbol-placement": "line", "symbol-spacing": 260, "text-max-angle": 30, "text-rotation-alignment": "map", "text-max-width": 99}),
        label("water-name-line", "water_name", ["==", ["geometry-type"], "LineString"], zoom((10, 11), (16, 14)), water_ink, ITALIC, 10,
              **{"symbol-placement": "line", "symbol-spacing": 340, "text-letter-spacing": 0.12, "text-max-width": 99}),
        label("waterway-name", "waterway", is_in("class", "river", "canal"), zoom((12, 11), (17, 13.5)), water_ink, ITALIC, 12,
              **{"symbol-placement": "line", "symbol-spacing": 360, "text-letter-spacing": 0.1, "text-max-width": 99}),
        label("park-name", "park", None, zoom((11, 10.5), (16, 12.5)), text["outdoor"], minz=11.5, sort=rank),
        label("peak", "mountain_peak", ["<=", rank, 4], 11, mix(ink, land, 0.2), minz=10, sort=rank,
              **{"text-field": ["concat", "▲\n", NAME, ["case", ["has", "ele"], ["concat", "\n", ["to-string", ["get", "ele"]], " m"], ""]]}),
        label("road-name", "transportation_name", is_in("class", "tertiary", "secondary"), zoom((13, 11), (17, 14.5)), ink, BOLD, 13,
              paint={"text-halo-width": 2.3}, **{"symbol-placement": "line", "symbol-spacing": 300, "text-max-angle": 30, "text-rotation-alignment": "map", "text-max-width": 99}),
        label("road-name-major", "transportation_name", is_in("class", "primary", "trunk", "motorway"), zoom((12, 11.5), (17, 15.5)), ink, BOLD, 12.2,
              paint={"text-halo-width": 2.3}, **{"symbol-placement": "line", "symbol-spacing": 320, "text-max-angle": 30, "text-rotation-alignment": "map", "text-max-width": 99}),
        poi("poi-landmark", 12, [big, [">=", ["zoom"], 12], ["<=", rank, 60]], zoom((12, 10.5), (16, 12.5)), zoom((12, 0.7), (16, 0.95)), pad=6),
    ]
    # Landmarks also wait for their own zoom (stations first, then malls, fuel, parks...).
    landmark = layers.pop()
    for step in sorted({d["z"] for d in cat.ICONS.values() if d["z"] <= 14.5}):
        icons = [i for i, d in cat.ICONS.items() if d["z"] == step and i != "airport"]
        if not icons:
            continue
        piece = json.loads(json.dumps(landmark))
        piece["id"] = f"poi-landmark-{str(step).replace('.', '_')}"
        piece["minzoom"] = step
        piece["filter"] = [*shown, ["match", icon, icons, True, False], ["<=", rank, 45 if step >= 14 else 25]]
        layers.append(piece)

    def shields(id_, image, flt, color, minz):
        return {"id": id_, "type": "symbol", "source": "omt", "source-layer": "transportation_name", "minzoom": minz,
                "filter": ["all", ["has", "ref"], ["<=", ["length", ["get", "ref"]], 8], flt],
                "layout": {"symbol-placement": "line", "symbol-spacing": 420, "icon-image": image, "icon-text-fit": "both",
                           "icon-text-fit-padding": [1.5, 3.5, 1.5, 3.5], "icon-rotation-alignment": "viewport", "text-rotation-alignment": "viewport",
                           "text-field": ["get", "ref"], "text-font": BOLD, "text-size": zoom((6, 9), (14, 10.5)), "text-padding": 12, "icon-padding": 12},
                "paint": {"text-color": color}}

    layers.append(label("junction-name", "transportation_name", ["all", ["==", ["geometry-type"], "Point"], ["==", ["get", "subclass"], "junction"]], zoom((12, 10), (16, 12)), ink, BOLD, 12.5,
                        **{"text-field": ["coalesce", ["get", "ref"], ["get", "name:latin"], ["get", "name"]]}))
    ref2 = ["slice", ["get", "ref"], 0, 2]
    national = ["match", ref2, ["NH", "NE", "AH"], True, False]
    state = ["match", ref2, ["SH"], True, False]
    layers += [
        shields("shield-road", "shield-road", ["all", ["!", national], ["!", state], is_in("class", "motorway", "trunk", "primary")], ink, 9),
        shields("shield-state", "shield-state", state, "#2B2205", 8),
        shields("shield-national", "shield-national", national, "#FFFFFF", 6),
        {"id": "airport", "type": "symbol", "source": "omt", "source-layer": "aerodrome_label", "minzoom": 8.5,
         "filter": ["all", HAS_NAME, ["any", ["has", "iata"], [">=", ["zoom"], 12]]],
         "layout": {"icon-image": "airport", "icon-size": 0.9, "text-field": ["case", ["has", "iata"], ["concat", NAME, "\n", ["get", "iata"]], NAME],
                    "text-font": BOLD, "text-size": zoom((9, 10.5), (14, 13)), "text-anchor": "top", "text-offset": [0, 1.0], "text-max-width": 9, "text-optional": True},
         "paint": {"text-color": text["transit"], **halo_paint}},
    ]
    caps = {"text-transform": "uppercase"}
    soft = mix(ink, land, 0.22)
    layers += [
        label("place-small", "place", is_in("class", "neighbourhood", "hamlet", "isolated_dwelling", "locality"), zoom((13, 10.5), (16, 12.5)), soft,
              minz=13, maxz=17.5, sort=rank, **{**caps, "text-letter-spacing": 0.08}),
        label("place-village", "place", is_in("class", "village"), zoom((10, 10.5), (15, 14)), ink, minz=10, maxz=17, sort=rank),
        label("place-suburb", "place", is_in("class", "suburb", "quarter"), zoom((11, 10.5), (15, 14)), soft, BOLD, 11, 16.5, sort=rank,
              **{**caps, "text-letter-spacing": 0.1}),
        label("place-island", "place", is_in("class", "island"), zoom((9, 10.5), (14, 13)), soft, ITALIC, 8.5),
        label("place-town", "place", is_in("class", "town"), zoom((7, 10.5), (12, 14), (15, 18)), ink, minz=7.5, maxz=15.5, sort=rank),
        label("place-state", "place", is_in("class", "state", "province"), zoom((4, 10), (8, 14)), mix(ink, land, 0.36), minz=4, maxz=8.5, sort=rank,
              **{**caps, "text-letter-spacing": 0.16}),
        label("place-city", "place", ["all", is_in("class", "city"), [">", rank, 6]], zoom((6, 11), (10, 15), (14, 22)), ink, BOLD, 5.5, 14.5, sort=rank),
        label("place-city-large", "place", ["all", is_in("class", "city"), ["<=", rank, 6]], zoom((3, 11), (6, 14), (10, 19), (14, 26)), ink, BOLD, 3, 14, sort=rank),
        label("place-country", "place", is_in("class", "country"), zoom((1, 10), (4, 14), (7, 18)), ink, BOLD, 1, 7, sort=rank, **{**caps, "text-letter-spacing": 0.14}),
        label("place-continent", "place", is_in("class", "continent"), 13, soft, BOLD, 0, 2, **{**caps, "text-letter-spacing": 0.2}),
    ]
    layers.append(label("water-name", "water_name", ["==", ["geometry-type"], "Point"], zoom((1, 11), (8, 14), (15, 15)), water_ink, ITALIC,
                        **{"text-letter-spacing": 0.12, "text-max-width": 7}))

    layers.append(app_places("poi-results", "results", 12.5, 1.25, BOLD, 1, **{"icon-allow-overlap": True}))

    meta = {"generated-by": "tools/themegen/generate.py", "theme": theme["id"], "sprite": sprites.fingerprint(m)}
    if variant:
        meta["variant"] = variant
    return {
        "version": 8, "name": f"Waypoint {theme['name']}" + (f" ({variant})" if variant else ""), "metadata": meta,
        "sources": {
            "omt": TILES,
            "buildings": MORE_BUILDINGS,
            "terrain": TERRAIN_SOURCE,
            "places": {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}, "attribution": "Overture Maps Foundation"},
            "results": {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}},
        },
        "light": {"anchor": "viewport", "color": "#FFFFFF", "intensity": 0.22 if dark else 0.16, "position": [1.2, 210, 40]},
        "sprite": sprite, "glyphs": GLYPHS, "layers": layers,
    }


def dumps(doc: dict) -> str:
    """One layer per line: small files, readable diffs."""
    head = {k: v for k, v in doc.items() if k != "layers"}
    body = ",\n".join("  " + json.dumps(layer, separators=(",", ":"), ensure_ascii=False) for layer in doc["layers"])
    return json.dumps(head, indent=1, ensure_ascii=False)[:-2] + ',\n "layers": [\n' + body + "\n ]\n}\n"


def outputs_for(theme: dict, folder: pathlib.Path) -> list[tuple[pathlib.Path, dict, dict, str]]:
    """(style file, style, colours, sprite base name). Built-in sprites are assets; packs get their folder at install."""
    prefix = f"asset://themes/{theme['id']}/" if folder.parent == BUILT_IN else "wp-pack://"
    out = [(folder / theme.get("style", "style.json"), None, theme["map"], "sprite")]
    for name, filename in (theme.get("variants") or {}).items():
        tokens = (theme.get("mapVariants") or {}).get(name)
        # A variant without its own colours is the base look: share its sprite sheet.
        out.append((folder / filename, name, {**theme["map"], **(tokens or {})}, f"sprite-{name}" if tokens else "sprite"))
    return [(path, style(theme, m, variant, prefix + sprite), m, sprite) for path, variant, m, sprite in out]


def offline_style(buildings: bool = True) -> dict:
    """The shared tiles and every font the worlds use, with no pictures or colours: those are in the app already."""
    fonts = [{"id": f"font-{i}", "type": "symbol", "source": "omt", "source-layer": "place", "layout": {"text-field": ["get", "name"], "text-font": font}}
             for i, font in enumerate((REGULAR, BOLD, ITALIC))]
    return {"version": 8, "name": "Waypoint offline download", "glyphs": GLYPHS,
            "sources": {"omt": TILES, "terrain": TERRAIN_SOURCE, **({"buildings": MORE_BUILDINGS} if buildings else {})},
            "layers": [{"id": "hills", "type": "hillshade", "source": "terrain"},
                       *([{"id": "building-more", "type": "fill", "source": "buildings", "source-layer": "building"}] if buildings else []), *fonts]}


def main() -> None:
    check = "--check" in sys.argv
    stale = []
    for manifest in [f for d in (BUILT_IN, PACKS) if d.is_dir() for f in sorted(d.glob("*/theme.json"))]:
        theme = json.loads(manifest.read_text(encoding="utf-8"))
        drawn = set()
        for path, doc, m, sprite in outputs_for(theme, manifest.parent):
            text, sheet = dumps(doc), manifest.parent / sprite
            files = [pathlib.Path(f"{sheet}{s}{e}") for s in sprites.SCALES for e in (".png", ".json")]
            old = path.read_text(encoding="utf-8") if path.exists() else ""
            current = f'"sprite": "{doc["metadata"]["sprite"]}"' in old and all(f.exists() for f in files)
            if check:
                if old != text or not current:
                    stale.append(str(path))
                continue
            if sprite not in drawn and not current:
                sprites.write(m, sheet)
            drawn.add(sprite)
            path.write_text(text, encoding="utf-8", newline="\n")
            print("wrote", path.relative_to(ROOT), f"{len(text) // 1024} KB")
    for path, text in ((OFFLINE_OLD, dumps(offline_style(False))), (OFFLINE, dumps(offline_style()))):
        if not check:
            path.write_text(text, encoding="utf-8", newline="\n")
        elif not path.exists() or path.read_text(encoding="utf-8") != text:
            stale.append(str(path))
    if stale:
        print("Out of date (run tools/themegen/generate.py):", *stale, sep="\n  ")
        sys.exit(1)


if __name__ == "__main__":
    main()
