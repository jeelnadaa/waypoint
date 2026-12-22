"""Sprite sheets for the map: category badges, highway shields and one-way arrows, coloured per world.

Needs `pip install resvg-py pillow` to draw. Checking that sheets are current needs neither (see `fingerprint`).
"""
from __future__ import annotations

import hashlib
import io
import json
import pathlib
import re

import categories as cat

HERE = pathlib.Path(__file__).resolve().parent
ICONS = HERE / "icons"
VERSION = "5"      # bump when the drawing code changes
BADGE = 24         # css px, including the halo
SCALES = {"": 1, "@2x": 3}  # the "@2x" sheet really is 3x (declared as pixelRatio 3): sharp on phones such as the Pixel 8


def rgb(c: str) -> tuple[int, int, int]:
    s = c.lstrip("#")[-6:]
    return tuple(int(s[i:i + 2], 16) for i in (0, 2, 4))


def mix(a: str, b: str, t: float) -> str:
    return "#" + "".join(f"{round(x + (y - x) * t):02X}" for x, y in zip(rgb(a), rgb(b)))


def luminance(c: str) -> float:
    ch = [v / 255 / 12.92 if v / 255 <= 0.03928 else ((v / 255 + 0.055) / 1.055) ** 2.4 for v in rgb(c)]
    return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2]


def contrast(a: str, b: str) -> float:
    """WCAG 2 contrast ratio."""
    hi, lo = sorted((luminance(a), luminance(b)), reverse=True)
    return (hi + 0.05) / (lo + 0.05)


def legible(ink: str, under: str, ratio: float) -> str:
    """[ink], moved toward white or black only as far as it takes to be read on [under]."""
    end = "#FFFFFF" if contrast("#FFFFFF", under) > contrast("#000000", under) else "#000000"
    for step in range(21):
        c = mix(ink, end, step / 20)
        if contrast(c, under) >= ratio:
            return c
    return end


def is_dark(m: dict) -> bool:
    return luminance(m["land"]) < 0.18


def family_color(name: str, m: dict) -> str:
    """Category colour, pulled a little toward the world's own ink so badges belong to it."""
    base = cat.FAMILIES[name][1 if is_dark(m) else 0]
    return mix(base, m["label"], m.get("poiTint", 0.14))


def shape(kind: str, size: float, inset: float) -> str:
    a, b, c = inset, size - inset, size / 2
    r = c - inset
    if kind == "square":
        return f'<rect x="{a}" y="{a}" width="{b - a}" height="{b - a}" rx="{size * 0.2}"'
    if kind == "pixel":
        return f'<rect x="{a}" y="{a}" width="{b - a}" height="{b - a}" rx="0"'
    if kind == "hex":
        pts = " ".join(f"{c + r * x:.2f},{c + r * y:.2f}" for x, y in
                       [(0, -1.04), (0.94, -0.52), (0.94, 0.52), (0, 1.04), (-0.94, 0.52), (-0.94, -0.52)])
        return f'<polygon points="{pts}" stroke-linejoin="round"'
    if kind == "diamond":
        k = r * 1.08
        return f'<rect x="{c - k * 0.78}" y="{c - k * 0.78}" width="{k * 1.56}" height="{k * 1.56}" rx="3" transform="rotate(45 {c} {c})"'
    return f'<circle cx="{c}" cy="{c}" r="{r}"'


def glyph(icon: str) -> str:
    """The icon's shapes, scaled to a 15 x 15 box and without their own colours."""
    s = (ICONS / f"{icon}.svg").read_text(encoding="utf-8")
    body = re.search(r"<svg[^>]*>(.*)</svg>", s, re.S).group(1)
    box = float(re.search(r'viewBox="[\d.]+ [\d.]+ ([\d.]+)', s).group(1))
    if box != 15:
        body = f'<g transform="scale({15 / box:.5f})">{body}</g>'
    return re.sub(r'\s(fill|id|style)="(?!none|evenodd)[^"]*"', "", body)


def badge(icon: str, m: dict) -> str:
    fill = family_color(cat.family(icon), m)
    ink = "#FFFFFF" if luminance(fill) < 0.28 else mix(m["land"] if is_dark(m) else "#101010", "#000000", 0.35)
    kind = m.get("poiShape", "circle")
    g = 13.2 if kind != "diamond" else 11.6
    off = (BADGE - g) / 2
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {BADGE} {BADGE}">'
            f'{shape(kind, BADGE, 1.1)} fill="{m["labelHalo"]}" fill-opacity="0.95"/>'
            f'{shape(kind, BADGE, 2.4)} fill="{fill}"/>'
            f'<g transform="translate({off} {off}) scale({g / 15})" fill="{ink}">{glyph(icon)}</g></svg>')


def shield(fill: str, stroke: str, radius: float) -> str:
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 18"><rect x="1" y="1" width="22" height="16" rx="{radius}" '
            f'fill="{fill}" stroke="{stroke}" stroke-width="1.4"/></svg>')


def drawings(m: dict) -> dict[str, tuple[str, int, int, dict]]:
    """name -> (svg, width, height, extra sprite fields)."""
    dark = is_dark(m)
    out = {i: (badge(i, m), BADGE, BADGE, {}) for i in cat.all_icons()}
    stretch = {"stretchX": [[7, 17]], "stretchY": [[6, 12]], "content": [5, 3, 19, 15]}
    square = m.get("poiShape") == "pixel"
    national = "#1F7747" if not dark else "#2A7049"
    out["shield-national"] = (shield(national, "#FFFFFF", 0 if square else 4), 24, 18, stretch)
    out["shield-state"] = (shield("#F4C542", "#4A3A08", 0 if square else 4), 24, 18, stretch)
    out["shield-road"] = (shield(m["labelHalo"], mix(m["label"], m["labelHalo"], 0.25), 0 if square else 4), 24, 18, stretch)
    arrow = mix(m["label"], m["roadMinor"], 0.28)
    out["oneway"] = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 10"><path d="M1.5 5h11M9 1.6 12.8 5 9 8.4" fill="none" '
                     f'stroke="{arrow}" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/></svg>', 16, 10, {})
    return out


def fingerprint(m: dict) -> str:
    """Hash of everything a sheet is drawn from, stored in the style: a stale sheet is caught without redrawing it."""
    h = hashlib.sha256(VERSION.encode())
    for name, (svg, w, hh, extra) in sorted(drawings(m).items()):
        h.update(json.dumps([name, svg, w, hh, extra]).encode())
    return h.hexdigest()[:16]


def write(m: dict, base: pathlib.Path) -> None:
    import resvg_py
    from PIL import Image

    items = sorted(drawings(m).items(), key=lambda kv: (-kv[1][2], kv[0]))
    for suffix, scale in SCALES.items():
        cols, x, y, row = 12 * (BADGE + 1), 0, 0, 0
        placed = {}
        for name, (_, w, h, _) in items:
            if x + w > cols:
                x, y, row = 0, y + row + 1, 0
            placed[name] = (x, y)
            x, row = x + w + 1, max(row, h)
        sheet = Image.new("RGBA", (cols * scale, (y + row) * scale))
        index = {}
        for name, (svg, w, h, extra) in items:
            png = bytes(resvg_py.svg_to_bytes(svg_string=svg, width=w * scale, height=h * scale))
            px, py = placed[name]
            sheet.paste(Image.open(io.BytesIO(png)).convert("RGBA").resize((w * scale, h * scale)), (px * scale, py * scale))
            scaled = {k: ([[a * scale for a in r] for r in v] if k.startswith("stretch") else [a * scale for a in v]) for k, v in extra.items()}
            index[name] = {"x": px * scale, "y": py * scale, "width": w * scale, "height": h * scale, "pixelRatio": scale, **scaled}
        sheet.quantize(256, method=Image.Quantize.FASTOCTREE).save(f"{base}{suffix}.png", optimize=True)
        pathlib.Path(f"{base}{suffix}.json").write_text(json.dumps(dict(sorted(index.items())), separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")
