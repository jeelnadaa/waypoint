"""Builds a voice pack folder: clips/*.ogg + voice.json + SOURCE.md (SPEC.md §6.2)."""
from __future__ import annotations

import json
import pathlib
import shutil
import time

from . import adapters, qa, script

ASSETS = script.ROOT / "app" / "src" / "main" / "assets" / "voices"
# Downloadable packs (SPEC.md §5.4): published to the "packs" release, not built into the APK.
PACKS = script.ROOT / "packs" / "voices"


def build(char_dir: pathlib.Path, adapter_name: str, takes: int = 3, out_root: pathlib.Path | None = None,
          units: str = "both", use_asr: bool = True, log=None, only: set[str] | None = None,
          batch_size: int = 1, adapter=None, checker=None, stats_out: dict | None = None) -> dict:
    """Builds the whole pack, or with [only] ("event/slot#variant" keys) regenerates just those lines of an
    existing pack and keeps every other clip as it is. Pass [adapter]/[checker] to reuse loaded models across characters."""
    log = log or (lambda *a: print(*a, flush=True))
    t_start = time.time()
    character = script.load_character(char_dir)
    # Only characters marked `builtin: true` ship inside the APK; the rest are downloadable packs.
    out_root = out_root or (ASSETS if character.get("builtin") else PACKS)
    out_root.mkdir(parents=True, exist_ok=True)
    lines = script.expand(character, units)
    leaks = script.default_word_leaks(character, lines)
    if leaks:
        raise ValueError(f"lines use default words instead of the world's: {leaks[:3]}")
    adapter = adapter or adapters.get(adapter_name)
    checker = checker or qa.Checker(use_asr=use_asr)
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
    targets = []
    for line in lines:
        manifest_lines.setdefault(line.event, {}).setdefault(line.slot, []).append({"file": line.file, "text": line.text})
        if not only or line.key in only:
            targets.append(line)

    best_map: dict[str, tuple[adapters.Audio, qa.TakeReport]] = {}
    pending = list(targets)
    synth_seconds = 0.0
    for seed in range(takes):
        if not pending:
            break
        # Bucket by text length so short alerts aren't padded to long sentences in GPU batches.
        ordered = sorted(pending, key=lambda l: len(l.text)) if batch_size > 1 else pending
        next_pending = []
        step = max(1, batch_size)
        for i in range(0, len(ordered), step):
            chunk = ordered[i:i + step]
            t0 = time.time()
            audios = adapter.synthesize_batch([(l.text, l.style) for l in chunk], voice, character.get("speed", 1.0), seed)
            synth_seconds += time.time() - t0
            for line, raw in zip(chunk, audios):
                audio = qa.normalize(qa.trim_silence(raw))
                report = checker.check(line.text, audio)
                prev = best_map.get(line.key)
                if prev is None or (report.ok, report.score) > (prev[1].ok, prev[1].score):
                    best_map[line.key] = (audio, report)
                if not (report.ok and (report.transcript is not None or not use_asr)):
                    next_pending.append(line)
            done_now = len(targets) - len(next_pending) - (len(ordered) - min(i + step, len(ordered)))
            if batch_size > 1 or (i + step) % 25 < step:
                log(f"  [{character['id']}] take {seed + 1}/{takes}: {min(i + step, len(ordered))}/{len(ordered)} ({done_now}/{len(targets)} verified)")
        pending = next_pending

    rejected = 0
    rejected_lines = []
    total_audio_s = 0.0
    for line in targets:
        best, best_report = best_map[line.key]
        total_audio_s += len(best.samples) / best.rate
        if not best_report.ok:
            rejected += 1
            reason = f"{line.event}/{line.slot}#{line.variant}: {'; '.join(best_report.problems)}"
            rejected_lines.append(reason)
            log(f"  ! {reason} (kept best take)")
        qa.encode_ogg(best, str(out / line.file), qa.THEME_FX.get(character.get("fx", ""), ""))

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
    if "|" in voice:
        source_voice, source_prompt = [p.strip() for p in voice.split("|", 1)]
    else:
        source_voice, source_prompt = voice, character.get("design_prompt", "")
    design_note = (
        f"Voice style instruction: \"{source_prompt}\"\n\n"
        if adapter_name in ("qwen3", "qwen3_custom") and source_prompt else ""
    )
    (out / "SOURCE.md").write_text(
        f"# {character['name']}\n\n"
        + (f"Character voice performed by the ElevenLabs stock voice \"{voice.split('|')[1]}\" (`{adapters.ElevenLabsAdapter.MODEL}`), "
           f"generated on the owner's paid plan. A licensed library voice, not cloned by or for this project.\n\n"
           if adapter_name == "elevenlabs" else
           f"Original character voice. Generated with the `{adapter_name}` model "
           f"(model voice `{source_voice}`), not cloned from any real person.\n\n") +
        f"{design_note}"
        f"Model license: {character['licenses'].get(adapter_name, 'test adapter, not for release')}\n\n"
        f"Script: tools/voicegen/characters/{character['id']}/character.yaml. Regenerate with "
        f"`python -m voicegen build {character['id']} --model {adapter_name}`.\n",
        encoding="utf-8", newline="\n",
    )
    if final.exists():
        shutil.rmtree(final)
    out.rename(final)
    clip_bytes = sum(p.stat().st_size for p in (final / "clips").glob("*.ogg"))
    elapsed = time.time() - t_start
    if stats_out is not None:
        stats_out[character["id"]] = {
            "id": character["id"],
            "model": adapter_name,
            "lines": len(targets),
            "passed": len(targets) - rejected,
            "rejected": rejected,
            "rejected_lines": rejected_lines,
            "audio_seconds": round(total_audio_s, 1),
            "synth_seconds": round(synth_seconds, 1),
            "elapsed_seconds": round(elapsed, 1),
            "rtf": round(synth_seconds / max(total_audio_s, 0.1), 2),
            "size_mb": round(clip_bytes / (1024 * 1024), 2),
            "avg_clip_s": round(total_audio_s / max(len(targets), 1), 2),
        }
    if getattr(adapter, "credits", 0):
        log(f"  credits spent so far in this run: {adapter.credits}")
    log(f"{character['id']}: {len(targets)} lines generated, {rejected} below the QA bar ({clip_bytes / (1024 * 1024):.2f} MB, {elapsed:.1f}s)")
    return manifest


def build_all(char_dirs: list[pathlib.Path], adapter_name: str, takes: int = 3, out_root: pathlib.Path | None = None,
              units: str = "both", use_asr: bool = True, batch_size: int = 8, stats_path: pathlib.Path | None = None,
              log=None) -> dict:
    """Loads TTS model and Whisper QA checker once, then builds every listed character pack."""
    log = log or (lambda *a: print(*a, flush=True))
    t0 = time.time()
    adapter = adapters.get(adapter_name)
    checker = qa.Checker(use_asr=use_asr)
    log(f"Loaded {adapter_name} + QA (asr={use_asr}) in {time.time() - t0:.1f}s")
    stats: dict = {}
    for cdir in char_dirs:
        build(cdir, adapter_name, takes=takes, out_root=out_root, units=units, use_asr=use_asr,
              log=log, batch_size=batch_size, adapter=adapter, checker=checker, stats_out=stats)
    if stats_path is not None:
        stats_path.parent.mkdir(parents=True, exist_ok=True)
        stats_path.write_text(json.dumps(stats, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    return stats
