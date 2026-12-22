"""Automatic quality checks and post-processing for generated takes (SPEC.md §6.3 steps 5 and 7)."""
from __future__ import annotations

import os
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


PEAK = 0.84  # -1.5 dBFS, a little room for the Opus encoder


def limit(x: np.ndarray, rate: int, ceiling: float = PEAK) -> np.ndarray:
    """Turns single peaks down for a few milliseconds, so they do not decide how loud the whole line can be."""
    from scipy.ndimage import minimum_filter1d, uniform_filter1d
    ahead = max(1, int(rate * 0.004)) * 2 + 1
    need = np.minimum(1.0, ceiling / np.maximum(np.abs(x), 1e-9))
    # The gain is down before the peak arrives (minimum over the window), and moves smoothly (average over it).
    gain = uniform_filter1d(minimum_filter1d(need, ahead * 2, mode="nearest"), ahead, mode="nearest")
    return np.clip(x * gain, -ceiling, ceiling)


def normalize(a: Audio, target_lufs: float = TARGET_LUFS) -> Audio:
    """The same loudness for every line (EBU R128 via pyloudnorm when installed, RMS otherwise), peaks held at -1.5 dBFS."""
    x = a.samples.astype(np.float64)

    def loudness(y):
        if len(y) > a.rate * 0.4:
            try:
                import pyloudnorm as pyln
                loud = pyln.Meter(a.rate).integrated_loudness(y)
                if np.isfinite(loud):
                    return loud
            except ImportError:
                pass
        return 20 * np.log10(np.sqrt(np.mean(y ** 2)) + 1e-9) - 3

    # Holding the peaks takes some loudness away again; a few rounds get it back.
    for _ in range(4):
        short = target_lufs - loudness(x)
        if abs(short) < 0.3:
            break
        x = limit(x * 10 ** (min(short, 40) / 20), a.rate)
    return Audio(limit(x, a.rate).astype(np.float32), a.rate)


_ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split()
_TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split()
_SPELLING = {"metres": "meters", "metre": "meter", "kilometres": "kilometers", "kilometre": "kilometer", "aight": "alright",
             "ok": "okay", "km": "kilometers", "m": "meters", "mi": "miles", "ft": "feet",
             # "a hundred" vs "100" (Whisper writes digits): articles and "one" carry no meaning here.
             "a": "", "an": "", "the": "", "and": "", "one": "",
             # Homophones Whisper cannot tell apart from the audio: the take said the right thing.
             "bare": "bear", "of": "off", "rite": "right", "write": "right", "root": "route", "rout": "route"}
# Compounds Whisper splits into two words.
_JOINS = {"round about": "roundabout", "u turn": "uturn", "turn around": "turnaround", "you turn": "uturn", "way point": "waypoint",
          "re tasking": "retasking", "spin in": "spinnin"}


def _number_words(n: int) -> str:
    if n < 20:
        return _ONES[n]
    if n < 100:
        return _TENS[n // 10] + ("" if n % 10 == 0 else " " + _ONES[n % 10])
    if n < 1000:
        return _ONES[n // 100] + " hundred" + ("" if n % 100 == 0 else " " + _number_words(n % 100))
    return _number_words(n // 1000) + " thousand" + ("" if n % 1000 == 0 else " " + _number_words(n % 1000))


def _words(s: str) -> list[str]:
    """Normalised words: numbers spelled out, British/American spelling unified, filler articles dropped."""
    s = s.lower().replace("'", "").replace("-", " ")
    s = re.sub(r"\d+", lambda m: " " + _number_words(int(m.group())) + " ", s)
    s = re.sub(r"[^a-z ]", " ", s)
    s = " " + " ".join(s.split()) + " "
    for a, b in _JOINS.items():
        s = s.replace(f" {a} ", f" {b} ")
    words = s.split()
    out = []
    for w in words:
        w = _SPELLING.get(w, w)
        if w.endswith("ing") and len(w) > 4:  # dialect g-dropping: "ridin'" is heard as "riding"
            w = w[:-1]
        if len(w) > 3 and w.endswith("s") and not w.endswith("ss"):  # "rights"/"right's" vs "right": same sound in fast speech
            w = w[:-1]
        if w:
            out.append(w)
    return out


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

    def __init__(self, use_asr: bool = True, max_seconds: float = 5.6):
        self.max_seconds = max_seconds
        self.asr = None
        if use_asr:
            try:
                from faster_whisper import WhisperModel
                # CPU by default: works everywhere. Set VOICEGEN_ASR_DEVICE=cuda when CUDA libraries are installed.
                import os
                device = os.environ.get("VOICEGEN_ASR_DEVICE", "cpu")
                model = os.environ.get("VOICEGEN_ASR_MODEL", "base.en")  # base.en: accurate enough for short scripted lines, fast on CPU
                self.asr = WhisperModel(model, device=device, compute_type="int8" if device == "cpu" else "float16",
                                        cpu_threads=int(os.environ.get("VOICEGEN_ASR_THREADS", "8")))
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
            tmp_path = None
            try:
                with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as f:
                    tmp_path = f.name
                    sf.write(tmp_path, a.samples, a.rate)
                segments, _ = self.asr.transcribe(tmp_path, language="en", beam_size=3)
                transcript = " ".join(s.text for s in segments).strip()
            finally:
                if tmp_path and os.path.exists(tmp_path):
                    os.unlink(tmp_path)
            wer = word_error_rate(text, transcript)
            # Short lines may miss one word (often a dialect word such as "changin'"); longer ones 15%.
            allowed = max(1, round(0.15 * len(_words(text)))) / max(1, len(_words(text)))
            if wer > allowed + 1e-9:
                problems.append(f"wrong words (WER {wer:.2f}): '{transcript}'")
        # Prefer correct words, then lengths that fit comfortably.
        score = (1 - wer) * 10 - max(0.0, dur - 3.0)
        return TakeReport(not problems, score, problems, transcript)


def encode_ogg(a: Audio, dest: str, fx: str = "") -> None:
    """Encode to Ogg/Opus 48 kHz mono via ffmpeg, with an optional theme effect chain (SPEC.md §6.3 step 7)."""
    ffmpeg = shutil.which("ffmpeg")
    if ffmpeg is None:
        raise RuntimeError("ffmpeg not found on PATH")
    with tempfile.TemporaryDirectory() as tmp:
        plain, dressed = os.path.join(tmp, "plain.wav"), os.path.join(tmp, "dressed.wav")
        sf.write(plain, a.samples, a.rate, subtype="FLOAT")
        if fx:
            subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-i", plain, "-af", "aresample=48000," + fx, "-ac", "1", "-c:a", "pcm_f32le", dressed], check=True)
            samples, rate = sf.read(dressed, dtype="float32")
            # An effect changes how loud a voice is; every world must be equally loud in the car.
            done = normalize(Audio(samples, rate))
            sf.write(plain, done.samples, done.rate, subtype="FLOAT")
        subprocess.run(
            [ffmpeg, "-y", "-loglevel", "error", "-i", plain, "-af", "aresample=48000", "-ac", "1",
             "-c:a", "libopus", "-b:a", "32k", "-application", "voip", dest],
            check=True,
        )


def pace(a: Audio, tempo: float) -> Audio:
    """Speaks faster or slower at the same pitch, for a voice whose recordings are too slow (costs no new recording)."""
    if abs(tempo - 1.0) < 0.01:
        return a
    with tempfile.TemporaryDirectory() as tmp:
        src, out = os.path.join(tmp, "in.wav"), os.path.join(tmp, "out.wav")
        sf.write(src, a.samples, a.rate, subtype="FLOAT")
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", src, "-af", f"atempo={tempo}", "-c:a", "pcm_f32le", out], check=True)
        samples, rate = sf.read(out, dtype="float32")
    return Audio(samples, rate)


def join(parts: list[Audio], gap_s: float = 0.09) -> Audio:
    """Recordings one after the other, equally loud, with a breath between them."""
    rate = parts[0].rate
    pieces = []
    for i, p in enumerate(parts):
        if i:
            pieces.append(np.zeros(int(gap_s * rate), np.float32))
        x = normalize(trim_silence(p, pad_s=0.03)).samples.copy()
        n = min(len(x) // 2, int(0.006 * rate))
        ramp = np.linspace(0, 1, n, dtype=np.float32)
        x[:n] *= ramp
        x[len(x) - n:] *= ramp[::-1]
        pieces.append(x)
    return Audio(np.concatenate(pieces), rate)


def dress(a: Audio, fx: str) -> Audio:
    """Sounds around the voice that a filter cannot make: the click and hiss of a radio, the wind of the wasteland."""
    if fx not in ("radio", "wasteland"):
        return a
    rng = np.random.default_rng(len(a.samples))
    x, rate = a.samples, a.rate
    if fx == "radio":
        click = rng.normal(0, 1, int(0.07 * rate)) * np.linspace(1, 0.2, int(0.07 * rate)) * 0.10
        tail = rng.normal(0, 1, int(0.11 * rate)) * np.linspace(1, 0, int(0.11 * rate)) ** 2 * 0.12
        x = np.concatenate([click, np.zeros(int(0.03 * rate)), x, np.zeros(int(0.02 * rate)), tail])
    level = 0.004 if fx == "radio" else 0.006
    x = x + rng.normal(0, 1, len(x)) * level
    return Audio(np.clip(x, -0.97, 0.97).astype(np.float32), rate)


# The room each world speaks in. Light on purpose: directions must stay clear over road noise.
THEME_FX = {
    "radio": "highpass=f=300,lowpass=f=3600,acompressor=threshold=-18dB:ratio=3",
    "room": "aecho=0.8:0.5:22:0.12",
    "car": "bass=g=3:f=140,aecho=0.8:0.4:14:0.10",
    "synth": "chorus=0.8:0.85:14|23:0.30|0.22:0.4|0.6:1.0|1.4,treble=g=2:f=5000,aecho=0.8:0.4:75:0.10",
    "arcade": "acompressor=threshold=-20dB:ratio=4:makeup=1.5,aecho=0.8:0.5:55|110:0.20|0.10",
    "hall": "aecho=0.8:0.6:70|140|230:0.18|0.11|0.06",
    "ship": "highpass=f=120,aecho=0.8:0.5:11|29:0.22|0.12",
    "wasteland": "highpass=f=170,lowpass=f=6000,acompressor=threshold=-20dB:ratio=3",
    "deck": "bass=g=3:f=130,aecho=0.8:0.5:38|80:0.14|0.07",
    "": "",
}
