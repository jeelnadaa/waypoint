"""Character scripts: expand templates into every (event, slot, variant) line with the theme's own words."""
from __future__ import annotations

import json
import pathlib
import re
from dataclasses import dataclass

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[3]
THEMES = ROOT / "app" / "src" / "main" / "assets" / "themes"
PACK_THEMES = ROOT / "packs" / "themes"

# Distance buckets, identical to DistanceBuckets.kt (core/nav).
METRIC = ["50m", "100m", "200m", "300m", "500m", "800m", "1km", "1.5km", "2km", "3km", "5km"]
IMPERIAL = ["100ft", "300ft", "500ft", "1000ft", "0.25mi", "0.5mi", "0.75mi", "1mi", "2mi", "3mi", "5mi"]
REQUIRED = ["depart", "turn_left", "turn_right", "arrive_soon", "arrive", "arrive_stop", "reroute"]
EVENTS = {
    "depart", "continue", "turn_left", "turn_right", "slight_left", "slight_right", "sharp_left", "sharp_right",
    "uturn", "keep_left", "keep_right", "ramp_left", "ramp_right", "exit_left", "exit_right", "merge",
    "roundabout", "ferry", "arrive_soon", "arrive", "arrive_stop", "reroute", "back_on_route",
    "speeding", "chatter", "roundabout_exit",
}
# "Take the second exit": spoken right after the roundabout line. Slot = exit number.
EXITS = {"1": "first", "2": "second", "3": "third", "4": "fourth", "5": "fifth", "6": "sixth"}
# Plain spoken distances; a character may override any of them in its script.
DEFAULT_DISTANCE_WORDS = {
    "50m": "fifty metres", "100m": "a hundred metres", "200m": "two hundred metres", "300m": "three hundred metres",
    "500m": "five hundred metres", "800m": "eight hundred metres", "1km": "one kilometre", "1.5km": "one and a half kilometres",
    "2km": "two kilometres", "3km": "three kilometres", "5km": "five kilometres",
    "100ft": "a hundred feet", "300ft": "three hundred feet", "500ft": "five hundred feet", "1000ft": "a thousand feet",
    "0.25mi": "a quarter mile", "0.5mi": "half a mile", "0.75mi": "three quarters of a mile", "1mi": "one mile",
    "2mi": "two miles", "3mi": "three miles", "5mi": "five miles",
}
PLACEHOLDER = re.compile(r"\{(lex:[a-z_]+|dist|Dist)\}")


@dataclass(frozen=True)
class Line:
    event: str
    slot: str  # bucket key or "now"
    variant: int
    text: str
    style: str = ""  # emotion/style hint for expressive models
    # Spoken one after the other ("Two hundred metres." + "Turn left."), so a distance is recorded once per voice.
    parts: tuple[str, ...] = ()

    @property
    def file(self) -> str:
        return f"clips/{self.event}_{self.slot.replace('.', '_')}_{chr(97 + self.variant)}.ogg"

    @property
    def key(self) -> str:
        """Stable id used by `voicegen build --only`, e.g. "turn_left/1mi#0"."""
        return f"{self.event}/{self.slot}#{self.variant}"


def load_character(char_dir: pathlib.Path) -> dict:
    return yaml.safe_load((char_dir / "character.yaml").read_text(encoding="utf-8"))


def theme_lexicon(theme_id: str) -> dict:
    for root in (THEMES, PACK_THEMES):
        candidate = root / theme_id / "theme.json"
        if candidate.is_file():
            manifest = json.loads(candidate.read_text(encoding="utf-8"))
            return manifest.get("lexicon", {})
    raise FileNotFoundError(f"theme '{theme_id}' not found in assets/themes or packs/themes")


def lex_word(lexicon: dict, key: str) -> str:
    value = lexicon.get(key)
    if isinstance(value, dict):
        return value.get("one") or value.get("other") or key
    if isinstance(value, str):
        return value
    raise KeyError(f"theme lexicon has no '{key}'")


def fill(template: str, lexicon: dict, dist: str | None) -> str:
    def sub(m: re.Match) -> str:
        token = m.group(1)
        if token.startswith("lex:"):
            return lex_word(lexicon, token[4:])
        if dist is None:
            raise ValueError(f"'{template}' uses a distance but the slot is 'now'")
        return dist[0].upper() + dist[1:] if token == "Dist" else dist
    return PLACEHOLDER.sub(sub, template).strip()


def _line(event: str, slot: str, variant: int, template: str, style: str, lexicon: dict, dist: str | None) -> Line:
    parts = tuple(fill(p, lexicon, dist) for p in template.split("|"))
    text = " ".join(parts)
    # On screen a line starts with a capital; the recording is shared with "In 200 metres, | turn left."
    shown = text[:1].upper() + text[1:]
    return Line(event, slot, variant, shown, style, parts if len(parts) > 1 or shown != text else ())


def expand(character: dict, units: str = "both") -> list[Line]:
    """Every line of a character: each event x slot x variant. Distance events get one line per bucket."""
    lexicon = theme_lexicon(character["theme"])
    words = {**DEFAULT_DISTANCE_WORDS, **character.get("distance_words", {})}
    buckets = (METRIC if units in ("metric", "both") else []) + (IMPERIAL if units in ("imperial", "both") else [])
    out: list[Line] = []
    for event, spec in character["lines"].items():
        if event not in EVENTS:
            raise ValueError(f"unknown event '{event}'")
        style = spec.get("style", "") if isinstance(spec, dict) else ""
        now = spec.get("now", []) if isinstance(spec, dict) else spec
        at = spec.get("at", []) if isinstance(spec, dict) else []
        for slot, nth in EXITS.items() if isinstance(spec, dict) and spec.get("exits") else ():
            for i, t in enumerate(spec["exits"]):
                out.append(_line(event, slot, i, t.replace("{nth}", nth), style, lexicon, None))
        for i, t in enumerate(now):
            out.append(_line(event, "now", i, t, style, lexicon, None))
        if at:
            for b in buckets:
                for i, t in enumerate(at):
                    out.append(_line(event, b, i, t, style, lexicon, words[b]))
    missing = [e for e in REQUIRED if not any(l.event == e for l in out)]
    if missing:
        raise ValueError(f"{character['id']}: missing required events {missing}")
    for line in out:
        if "{" in line.text or "}" in line.text:
            raise ValueError(f"unfilled placeholder in {line}")
    return out


def default_word_leaks(character: dict, lines: list[Line]) -> list[str]:
    """Lines that use a default term where the theme defines its own word (SPEC.md §6.6)."""
    lexicon = theme_lexicon(character["theme"])
    leaks = []
    for key, default in [("destination", "destination"), ("saved_places", "saved place")]:
        themed = lex_word(lexicon, key).lower()
        if themed == default:
            continue
        leaks += [l.text for l in lines if re.search(rf"\b{default}\b", l.text.lower())]
    return leaks
