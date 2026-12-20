"""Builds a voice pack folder: clips/*.ogg + voice.json + SOURCE.md (SPEC.md §6.2)."""
from __future__ import annotations

import json
import pathlib
import shutil

from . import adapters, qa, script

ASSETS = script.ROOT / "app" / "src" / "main" / "assets" / "voices"
# Downloadable packs (SPEC.md §5.4): published to the "packs" release, not built into the APK.
PACKS = script.ROOT / "packs" / "voices"


def build(char_dir: pathlib.Path, adapter_name: str, takes: int = 3, out_root: pathlib.Path | None = None,
          units: str = "both", use_asr: bool = True, log=None, only: set[str] | None = None) -> dict:
    """Builds the whole pack, or with [only] ("event/slot#variant" keys) regenerates just those lines of an
    existing pack and keeps every other clip as it is."""
    log = log or (lambda *a: print(*a, flush=True))
    character = script.load_character(char_dir)
    # Only characters marked `builtin: true` ship inside the APK; the rest are downloadable packs.
    out_root = out_root or (ASSETS if character.get("builtin") else PACKS)
    out_root.mkdir(parents=True, exist_ok=True)
    lines = script.expand(character, units)
    leaks = script.default_word_leaks(character, lines)
    if leaks:
        raise ValueError(f"lines use default words instead of the world's: {leaks[:3]}")
    adapter = adapters.get(adapter_name)
    checker = qa.Checker(use_asr=use_asr)
    # The test adapter needs no model voice; real models must have one configured.
    voice = character["voices"].get(adapter_name) or (character["id"] if adapter_name == "tone" else None)
    if voice is None:
        raise ValueError(f"{character['id']}: no voice configured for model '{adapter_name}'")
    final = out_root / character["id"]
    # Build next to the final folder and swap it in at the end: the app never sees a half-written pack.
    out = out_root / f".{character['id']}.partial"
    if out.exists():
        shutil.rmtree(out)
    if only:
        if not (final / "voice.json").exists():
            raise ValueError(f"{character['id']}: --only needs an existing pack to patch")
        known = {line.key for line in lines}
        unknown = sorted(set(only) - known)
        if unknown:
            raise ValueError(f"unknown lines: {unknown[:3]}")
        shutil.copytree(final, out)
    (out / "clips").mkdir(parents=True, exist_ok=True)
    manifest_lines: dict = {}
    rejected = 0
    for n, line in enumerate(lines, 1):
        manifest_lines.setdefault(line.event, {}).setdefault(line.slot, []).append({"file": line.file, "text": line.text})
        if only and line.key not in only:
            continue
        best, best_report = None, None
        for seed in range(takes):
            audio = adapter.synthesize(line.text, voice, line.style, character.get("speed", 1.0), seed)
            audio = qa.normalize(qa.trim_silence(audio))
            report = checker.check(line.text, audio)
            if best_report is None or (report.ok, report.score) > (best_report.ok, best_report.score):
                best, best_report = audio, report
            if report.ok and report.transcript is not None:
                break  # verified correct: no need for more takes
        if not best_report.ok:
            rejected += 1
            log(f"  ! {line.event}/{line.slot}#{line.variant}: {'; '.join(best_report.problems)} (kept best take)")
        qa.encode_ogg(best, str(out / line.file), qa.THEME_FX.get(character.get("fx", ""), ""))
        if n % 25 == 0:
            log(f"  {n}/{len(lines)} lines")
    manifest = {
        "schema": 1,
        "id": character["id"],
        "name": character["name"],
        "theme": character["theme"],
        "description": character["description"],
        "units": ["metric", "imperial"] if units == "both" else [units],
        "lines": manifest_lines,
    }
    (out / "voice.json").write_text(json.dumps(manifest, indent=1, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    (out / "SOURCE.md").write_text(
        f"# {character['name']}\n\n"
        f"Original character voice. Generated with the `{adapter_name}` model "
        f"(model voice `{voice}`), not cloned from any real person.\n\n"
        f"Model license: {character['licenses'].get(adapter_name, 'test adapter, not for release')}\n\n"
        f"Script: tools/voicegen/characters/{character['id']}/character.yaml. Regenerate with "
        f"`python -m voicegen build {character['id']} --model {adapter_name}`.\n",
        encoding="utf-8", newline="\n",
    )
    if final.exists():
        shutil.rmtree(final)
    out.rename(final)
    done = len(only) if only else len(lines)
    log(f"{character['id']}: {done} lines generated, {rejected} below the QA bar")
    return manifest
