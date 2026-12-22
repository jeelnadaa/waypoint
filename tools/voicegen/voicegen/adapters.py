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

    def synthesize_batch(self, items: list[tuple[str, str]], voice: str, speed: float = 1.0, seed: int = 0) -> list[Audio]:
        """Synthesize a batch of (text, style) items. Subclasses may override for true GPU batching."""
        return [self.synthesize(text, voice, style, speed, seed) for text, style in items]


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
    (for example one designed from a text description or rendered by Kokoro), never a recording of a real person without consent."""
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


class Qwen3TTSAdapter(Adapter):
    """Qwen3-TTS-12Hz-1.7B-Base (Apache-2.0): realistic, expressive speech using a pre-generated ORIGINAL
    reference clip designed from a text prompt with Qwen3-TTS-12Hz-1.7B-VoiceDesign (never a real person)."""
    name = "qwen3"
    MODEL_ID = "Qwen/Qwen3-TTS-12Hz-1.7B-Base"

    def __init__(self, device: str = "cuda"):
        import torch
        from qwen_tts import Qwen3TTSModel
        self._torch = torch
        use_cuda = device == "cuda" and torch.cuda.is_available()
        dtype = torch.bfloat16 if (use_cuda and torch.cuda.is_bf16_supported()) else (torch.float16 if use_cuda else torch.float32)
        self.model = Qwen3TTSModel.from_pretrained(
            self.MODEL_ID,
            device_map="cuda:0" if use_cuda else "cpu",
            dtype=dtype,
            attn_implementation="sdpa",
        )
        self._prompts: dict[str, object] = {}

    def _voice_prompt(self, ref_wav: str, ref_text: str):
        key = f"{ref_wav}|{ref_text}"
        if key not in self._prompts:
            self._prompts[key] = self.model.create_voice_clone_prompt(
                ref_audio=ref_wav,
                ref_text=ref_text,
            )
        return self._prompts[key]

    def _resolve_ref(self, voice: str):
        import pathlib
        ref_path = pathlib.Path(voice)
        if not ref_path.is_absolute():
            ref_path = pathlib.Path(__file__).resolve().parents[1] / voice
        ref_txt_path = ref_path.with_suffix(".txt")
        ref_text = ref_txt_path.read_text(encoding="utf-8").strip() if ref_txt_path.is_file() else ""
        return ref_path, ref_text

    def synthesize(self, text, voice, style="", speed=1.0, seed=0):
        return self.synthesize_batch([(text, style)], voice, speed=speed, seed=seed)[0]

    def synthesize_batch(self, items, voice, speed=1.0, seed=0):
        if not items:
            return []
        self._torch.manual_seed(seed)
        if self._torch.cuda.is_available():
            self._torch.cuda.manual_seed_all(seed)
        texts = [t for t, _ in items]
        ref_path, ref_text = self._resolve_ref(voice)
        if ref_text:
            prompt = self._voice_prompt(str(ref_path), ref_text)
            wavs, sr = self.model.generate_voice_clone(
                text=texts,
                language="English",
                voice_clone_prompt=prompt,
                max_new_tokens=110,
            )
        else:
            wavs, sr = self.model.generate_voice_clone(
                text=texts,
                language="English",
                ref_audio=str(ref_path),
                x_vector_only_mode=True,
                max_new_tokens=110,
            )
        return [Audio(np.asarray(w, dtype=np.float32).squeeze(), int(sr)) for w in wavs]


class Qwen3CustomVoiceAdapter(Adapter):
    """Qwen3-TTS-12Hz-1.7B-CustomVoice (Apache-2.0): realistic expressive speech using 7 distinct built-in studio
    speakers with natural-language style instructions (never cloned from any real person)."""
    name = "qwen3_custom"
    MODEL_ID = "Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice"

    def __init__(self, device: str = "cuda"):
        import torch
        from qwen_tts import Qwen3TTSModel
        self._torch = torch
        use_cuda = device == "cuda" and torch.cuda.is_available()
        dtype = torch.bfloat16 if (use_cuda and torch.cuda.is_bf16_supported()) else (torch.float16 if use_cuda else torch.float32)
        try:
            self.model = Qwen3TTSModel.from_pretrained(
                self.MODEL_ID,
                device_map="cuda:0" if use_cuda else "cpu",
                dtype=dtype,
                attn_implementation="sdpa",
                local_files_only=True,
            )
        except Exception:
            self.model = Qwen3TTSModel.from_pretrained(
                self.MODEL_ID,
                device_map="cuda:0" if use_cuda else "cpu",
                dtype=dtype,
                attn_implementation="sdpa",
            )

    def synthesize(self, text, voice, style="", speed=1.0, seed=0):
        return self.synthesize_batch([(text, style)], voice, speed=speed, seed=seed)[0]

    def synthesize_batch(self, items, voice, speed=1.0, seed=0):
        if not items:
            return []
        self._torch.manual_seed(seed)
        if self._torch.cuda.is_available():
            self._torch.cuda.manual_seed_all(seed)
        # `voice` is either "speaker" or "speaker|instruct text" so each character keeps its own persona.
        if "|" in voice:
            speaker, base_instruct = [p.strip() for p in voice.split("|", 1)]
        else:
            speaker, base_instruct = voice.strip(), ""
        style_hint = {
            "calm": " Calm, steady delivery.",
            "firm": " Firm, decisive delivery.",
            "excited": " Energetic, upbeat delivery.",
            "dramatic": " Slightly dramatic, expressive delivery.",
        }
        texts = [t for t, _ in items]
        instructs = [(base_instruct + style_hint.get(st, "")).strip() for _, st in items]
        wavs, sr = self.model.generate_custom_voice(
            text=texts,
            language=["English"] * len(texts),
            speaker=[speaker] * len(texts),
            instruct=instructs,
            max_new_tokens=110,
        )
        out = [Audio(np.asarray(w, dtype=np.float32).squeeze(), int(sr)) for w in wavs]
        if self._torch.cuda.is_available():
            self._torch.cuda.empty_cache()
        return out


class ElevenLabsAdapter(Adapter):
    """ElevenLabs API (paid: spends the owner's credits). Voices are ElevenLabs stock voices licensed for use, or
    made up from a written description with Voice Design ("...|designed"); never clones. The key comes from ELEVENLABS_API_KEY and is never written anywhere. Every answer is cached in
    tools/voicegen/cache, so re-running a build costs nothing for lines that have not changed.

    `voice` is "<voice_id>|<stock voice name>|<delivery>", where delivery is an audio tag such as "gruff, dry"."""
    name = "elevenlabs"
    MODEL = "eleven_v4"
    STYLE = {"firm": "commanding", "calm": "relaxed", "excited": "excited", "dramatic": "dramatic"}

    def __init__(self):
        import os
        import pathlib
        self.key = os.environ.get("ELEVENLABS_API_KEY", "").strip()
        self.cache = pathlib.Path(__file__).resolve().parents[1] / "cache" / "elevenlabs"
        self.cache.mkdir(parents=True, exist_ok=True)
        self.credits = 0
        self.budget = int(os.environ.get("ELEVENLABS_MAX_CREDITS", "6000"))
        self.MODEL = os.environ.get("ELEVENLABS_MODEL", self.MODEL)  # eleven_v4_turbo costs half

    def synthesize(self, text, voice, style="", speed=1.0, seed=0):
        import hashlib
        import json
        voice_id, _, delivery = (voice.split("|") + ["", ""])[:3]
        tag = ", ".join(x for x in (delivery.strip(), self.STYLE.get(style, "")) if x)
        body = {"text": f"[{tag}] {text}" if tag else text, "model_id": self.MODEL, "seed": 1000 + seed,
                "voice_settings": {"stability": 0.5, "similarity_boost": 0.8, "speed": max(0.7, min(1.2, speed))}}
        path = self.cache / (hashlib.sha256(json.dumps([voice_id, body], sort_keys=True).encode()).hexdigest()[:32] + ".mp3")
        if not path.exists():
            self._fetch(voice_id, body, path)
        return self._decode(path)

    def synthesize_batch(self, items, voice, speed=1.0, seed=0):
        from concurrent.futures import ThreadPoolExecutor
        with ThreadPoolExecutor(3) as pool:  # the plan allows three requests at once
            return list(pool.map(lambda it: self.synthesize(it[0], voice, it[1], speed, seed), items))

    def _fetch(self, voice_id, body, path):
        import json
        import time
        import urllib.error
        import urllib.request
        if not self.key:
            raise RuntimeError("set ELEVENLABS_API_KEY first")
        if self.credits >= self.budget:
            raise RuntimeError(f"stopped: {self.credits} credits spent in this run (ELEVENLABS_MAX_CREDITS)")
        url = f"https://api.elevenlabs.io/v1/text-to-speech/{voice_id}?output_format=mp3_44100_128"
        for attempt in range(6):
            req = urllib.request.Request(url, json.dumps(body).encode(), {"xi-api-key": self.key, "Content-Type": "application/json"})
            try:
                with urllib.request.urlopen(req, timeout=90) as r:
                    data = r.read()
                    self.credits += int(r.headers.get("character-cost") or 0)
                tmp = path.with_suffix(".tmp")
                tmp.write_bytes(data)
                tmp.replace(path)
                return
            except urllib.error.HTTPError as e:
                if e.code not in (429, 500, 502, 503) or attempt == 5:
                    raise RuntimeError(f"ElevenLabs {e.code}: {e.read()[:300]!r}") from None
            except (urllib.error.URLError, TimeoutError):
                if attempt == 5:
                    raise
            time.sleep(2 ** attempt)

    @staticmethod
    def _decode(path):
        import subprocess
        raw = subprocess.run(["ffmpeg", "-v", "error", "-i", str(path), "-f", "f32le", "-ac", "1", "-ar", "44100", "-"],
                             check=True, capture_output=True).stdout
        return Audio(np.frombuffer(raw, np.float32).copy(), 44100)


def get(name: str) -> Adapter:
    return {
        "tone": ToneAdapter,
        "kokoro": KokoroAdapter,
        "chatterbox": ChatterboxAdapter,
        "qwen3": Qwen3TTSAdapter,
        "qwen3_custom": Qwen3CustomVoiceAdapter,
        "elevenlabs": ElevenLabsAdapter,
    }[name]()
