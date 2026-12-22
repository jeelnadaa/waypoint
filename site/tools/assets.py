"""Copies what the site shares with the app: worlds, display fonts and a few recorded lines of every character.

    python site/tools/assets.py        (needs fonttools, brotli and ffmpeg)

The site never invents a world: names, colours, shapes, words and voices come from the packs in this repository.
"""
import json
import pathlib
import subprocess

ROOT = pathlib.Path(__file__).resolve().parents[2]
SITE = ROOT / "site"
ORDER = ["tactical", "street", "frontier", "neon", "blockworld", "retro", "fantasy", "ashlands", "inkblade", "deeporbit", "blacktide"]
LINES = ["depart", "reroute", "arrive", "speeding", "chatter"]


def one(v):
    return v if isinstance(v, str) else v["other"]


def folder(kind: str, name: str) -> pathlib.Path:
    for base in (ROOT / "app/src/main/assets" / kind, ROOT / "packs" / kind):
        if (base / name).is_dir():
            return base / name
    raise SystemExit(f"no {kind} pack named {name}")


ICONS = ["restaurant", "cafe", "bank", "lodging", "rail-metro", "place-of-worship", "hospital", "cinema", "museum", "fuel", "shop", "bar", "monument", "pharmacy", "parking", "star"]


def icons() -> None:
    """The app's own map symbols (Maki, public domain) in one 4 x 4 picture."""
    import io

    import resvg_py
    from PIL import Image

    sheet = Image.new("RGBA", (512, 512))
    for i, name in enumerate(ICONS):
        svg = (ROOT / "tools/themegen/icons" / f"{name}.svg").read_text(encoding="utf-8")
        png = Image.open(io.BytesIO(bytes(resvg_py.svg_to_bytes(svg_string=svg, width=84, height=84)))).convert("RGBA")
        white = Image.new("RGBA", png.size, (255, 255, 255, 0))
        white.putalpha(png.getchannel("A"))
        sheet.paste(white, (i % 4 * 128 + 22, i // 4 * 128 + 22))
    sheet.save(SITE / "static/data/icons.png", optimize=True)


def main() -> None:
    from fontTools import subset

    icons()

    worlds = []
    for wid in ORDER:
        d = folder("themes", wid)
        t = json.loads((d / "theme.json").read_text(encoding="utf-8"))
        font = SITE / "static/fonts" / f"{wid}.woff2"
        subset.main([str(d / t["fonts"].get("displayBold", t["fonts"]["display"])), f"--output-file={font}", "--flavor=woff2",
                     "--unicodes=U+0020-007E,U+00A0,U+00B7,U+2013,U+2014,U+2018,U+2019,U+201C,U+201D,U+2026", "--layout-features=*"])
        v = folder("voices", t["defaultVoice"])
        voice = json.loads((v / "voice.json").read_text(encoding="utf-8"))
        lines = {}
        for key in LINES:
            entries = voice["lines"][key]["now"]
            entry = entries[0] if isinstance(entries, list) else entries
            out = SITE / "static/voices" / f"{voice['id']}-{key}.mp3"
            subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", str(v / entry["file"]), "-ac", "1", "-b:a", "80k", str(out)], check=True)
            lines[key] = entry["text"]
        worlds.append(dict(id=wid, name=t["name"], line=t["description"], displayScale=t.get("displayScale", 1), ui=t["ui"], map=t["map"],
                           words={k: one(x) for k, x in t["lexicon"].items()},
                           voice=dict(id=voice["id"], name=voice["name"], about=voice["description"].split("—")[-1].strip(), lines=lines)))
    (SITE / "src/data/worlds.json").write_text(json.dumps(worlds, indent=1, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    print(len(worlds), "worlds")


if __name__ == "__main__":
    main()
