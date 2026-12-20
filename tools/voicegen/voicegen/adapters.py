"""TTS model adapters. Every adapter turns text into mono float32 audio at its own sample rate.

Models are chosen by a blind listening bake-off (SPEC.md §6.4); adding a model = adding an adapter.
Voices are original: built-in model speakers or designed voices, never clones of real people.
"""
from __future__ import annotations

import math
from dataclasses import dataclass

import numpy as np


@dataclass
class Audio:
    samples: np.ndarray  # float32 mono, -1..1
    rate: int


class Adapter:
    name = "base"

    def synthesize(self, text: str, voice: str, style: str = "", speed: float = 1.0, seed: int = 0) -> Audio:
        raise NotImplementedError


class ToneAdapter(Adapter):
    """Deterministic test adapter: a short tone whose length follows the text. Used by tests and dry runs."""
    name = "tone"

    def synthesize(self, text, voice, style="", speed=1.0, seed=0):
        rate = 24_000
        dur = max(0.4, len(text) * 0.055 / speed)
        t = np.arange(int(rate * dur)) / rate
        freq = 180 + (hash(voice) % 80) + seed * 3
        env = np.minimum(1, np.minimum(t / 0.02, (dur - t) / 0.05))
        return Audio((0.3 * np.sin(2 * math.pi * freq * t) * env).astype(np.float32), rate)


# Kokoro is deterministic: the same text and speed always give the same audio, so a seed alone cannot make a
# new take. Each take changes the pace a little, and slower takes also pause at commas (clearer words).
_TAKE_PACE = [1.0, 0.92, 1.06, 0.86, 0.97, 1.1, 0.9, 1.02]


def take_variant(text: str, speed: float, seed: int) -> tuple[str, float]:
    pace = _TAKE_PACE[seed % len(_TAKE_PACE)]
    if pace < 0.95:
        text = text.replace(", ", ". ")
    return text, speed * pace


class KokoroAdapter(Adapter):
    """Kokoro-82M (Apache-2.0): fast, small, runs on CPU or GPU. Built-in speakers such as am_onyx, am_puck, bm_george."""
    name = "kokoro"

    def __init__(self, lang: str = "a"):
        from kokoro import KPipeline  # imported lazily: heavy optional dependency
        self.pipelines = {}
        self.lang = lang
        self.KPipeline = KPipeline

    def _pipe(self, voice: str):
        lang = voice[0]  # 'a' American, 'b' British
        if lang not in self.pipelines:
            import torch
            device = "cuda" if torch.cuda.is_available() else "cpu"
            self.pipelines[lang] = self.KPipeline(lang_code=lang, repo_id="hexgrad/Kokoro-82M", device=device)
        return self.pipelines[lang]

    def synthesize(self, text, voice, style="", speed=1.0, seed=0):
        text, speed = take_variant(text, speed, seed)
        chunks = [np.asarray(audio, dtype=np.float32) for _, _, audio in self._pipe(voice)(text, voice=voice, speed=speed)]
        return Audio(np.concatenate(chunks) if chunks else np.zeros(1, np.float32), 24_000)


class ChatterboxAdapter(Adapter):
    """Chatterbox (MIT): expressive, emotion-exaggeration control. `voice` is a reference clip of an ORIGINAL voice
    (for example one rendered by Kokoro), never a recording of a real person without consent."""
    name = "chatterbox"

    def __init__(self, device: str = "cuda"):
        from chatterbox.tts import ChatterboxTTS
        self.model = ChatterboxTTS.from_pretrained(device=device)

    def synthesize(self, text, voice, style="", speed=1.0, seed=0):
        import torch
        torch.manual_seed(seed)
        exaggeration = {"calm": 0.35, "firm": 0.6, "excited": 0.85, "dramatic": 0.9}.get(style, 0.5)
        wav = self.model.generate(text, audio_prompt_path=voice, exaggeration=exaggeration, cfg_weight=0.5)
        return Audio(wav.squeeze(0).cpu().numpy().astype(np.float32), self.model.sr)


def get(name: str) -> Adapter:
    return {"tone": ToneAdapter, "kokoro": KokoroAdapter, "chatterbox": ChatterboxAdapter}[name]()
