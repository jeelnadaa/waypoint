"""Automatic quality checks and post-processing for generated takes (SPEC.md §6.3 steps 5 and 7)."""
from __future__ import annotations

import re
import shutil
import subprocess
import tempfile
from dataclasses import dataclass, field

import numpy as np
import soundfile as sf

from .adapters import Audio

TARGET_LUFS = -16.0


@dataclass
class TakeReport:
    ok: bool
    score: float
    problems: list[str] = field(default_factory=list)
    transcript: str | None = None


def trim_silence(a: Audio, threshold: float = 0.012, pad_s: float = 0.06) -> Audio:
    x = a.samples
    loud = np.where(np.abs(x) > threshold)[0]
    if len(loud) == 0:
        return a
    pad = int(pad_s * a.rate)
    return Audio(x[max(0, loud[0] - pad): min(len(x), loud[-1] + pad)], a.rate)


def normalize(a: Audio, target_lufs: float = TARGET_LUFS) -> Audio:
    """Loudness-normalise (EBU R128 via pyloudnorm when installed, RMS fallback) and keep peaks under -1 dBFS."""
    x = a.samples.astype(np.float64)
    try:
        import pyloudnorm as pyln
        meter = pyln.Meter(a.rate)
        loud = meter.integrated_loudness(x) if len(x) > a.rate * 0.4 else None
        if loud is not None and np.isfinite(loud):
            x = pyln.normalize.loudness(x, loud, target_lufs)
    except ImportError:
        rms = np.sqrt(np.mean(x ** 2)) or 1e-9
        x = x * (10 ** ((target_lufs + 3) / 20) / rms)
    peak = np.max(np.abs(x)) or 1
    if peak > 0.89:
        x = x * (0.89 / peak)
    return Audio(x.astype(np.float32), a.rate)


def _words(s: str) -> list[str]:
    return re.sub(r"[^a-z0-9 ]", " ", s.lower().replace("'", "")).split()


def word_error_rate(ref: str, hyp: str) -> float:
    r, h = _words(ref), _words(hyp)
    d = [[0] * (len(h) + 1) for _ in range(len(r) + 1)]
    for i in range(len(r) + 1):
        d[i][0] = i
    for j in range(len(h) + 1):
        d[0][j] = j
    for i in range(1, len(r) + 1):
        for j in range(1, len(h) + 1):
            d[i][j] = min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (r[i - 1] != h[j - 1]))
    return d[-1][-1] / max(1, len(r))


class Checker:
    """Rejects takes that are clipped, too long, too short or (with Whisper installed) say the wrong words."""

    def __init__(self, use_asr: bool = True, max_seconds: float = 4.5):
        self.max_seconds = max_seconds
        self.asr = None
        if use_asr:
            try:
                from faster_whisper import WhisperModel
                self.asr = WhisperModel("small.en", device="auto", compute_type="auto")
            except ImportError:
                self.asr = None

    def check(self, text: str, a: Audio) -> TakeReport:
        problems = []
        dur = len(a.samples) / a.rate
        if dur > self.max_seconds:
            problems.append(f"too long ({dur:.1f}s)")
        if dur < 0.25:
            problems.append("too short")
        clipped = float(np.mean(np.abs(a.samples) > 0.999))
        if clipped > 0.001:
            problems.append("clipping")
        transcript, wer = None, 0.0
        if self.asr is not None:
            with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as f:
                sf.write(f.name, a.samples, a.rate)
                segments, _ = self.asr.transcribe(f.name, language="en", beam_size=3)
                transcript = " ".join(s.text for s in segments).strip()
            wer = word_error_rate(text, transcript)
            if wer > 0.15:
                problems.append(f"wrong words (WER {wer:.2f}): '{transcript}'")
        # Prefer correct words, then lengths that fit comfortably.
        score = (1 - wer) * 10 - max(0.0, dur - 3.0)
        return TakeReport(not problems, score, problems, transcript)


def encode_ogg(a: Audio, dest: str, fx: str = "") -> None:
    """Encode to Ogg/Opus 48 kHz mono via ffmpeg, with an optional theme effect chain (SPEC.md §6.3 step 7)."""
    ffmpeg = shutil.which("ffmpeg")
    if ffmpeg is None:
        raise RuntimeError("ffmpeg not found on PATH")
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as f:
        sf.write(f.name, a.samples, a.rate)
        af = ["aresample=48000"] + ([fx] if fx else [])
        subprocess.run(
            [ffmpeg, "-y", "-loglevel", "error", "-i", f.name, "-af", ",".join(af), "-ac", "1",
             "-c:a", "libopus", "-b:a", "32k", "-application", "voip", dest],
            check=True,
        )


THEME_FX = {
    # Radio band-pass and light compression for the military voice.
    "radio": "highpass=f=300,lowpass=f=3400,acompressor=threshold=-18dB:ratio=3",
    "room": "aecho=0.8:0.5:22:0.12",
    "": "",
}
