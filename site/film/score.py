"""The film's sound: python film/score.py <out folder>. Everything is synthesised here (no samples), except the app's own recorded voices.

One motif of four notes (D A G C) is played by a different instrument in every world. All times come from timeline.json.
"""
import json, subprocess, sys
from pathlib import Path
import numpy as np
from scipy.signal import butter, sosfilt, fftconvolve, resample_poly

HERE = Path(__file__).resolve().parent; SITE = HERE.parent; OUT = Path(sys.argv[1]); OUT.mkdir(parents=True, exist_ok=True)
TL = json.loads((HERE / "timeline.json").read_text(encoding="utf-8")); DUR = TL["duration"]; SR = 48000; N = int((DUR + 1) * SR); rng = np.random.default_rng(7)
music, drums, fx, wet, voice = (np.zeros((N, 2)) for _ in range(5))

T = lambda d: np.arange(int(d * SR)) / SR
hz = lambda m: 440 * 2 ** ((m - 69) / 12)
def filt(x, f, kind="low", o=2): return sosfilt(butter(o, np.clip(np.array(f) / (SR / 2), 1e-4, .99), kind, output="sos"), x)
def env(t, a=.004, d=.2, s=.0, r=.03):
    e = np.minimum(t / a, 1) * (s + (1 - s) * np.exp(-np.maximum(t - a, 0) / d)); k = min(len(t), int(r * SR)); e[-k:] *= np.linspace(1, 0, k); return e
def saw(f, t, n=1, det=.006): return sum(2 * ((f * (1 + det * (i - (n - 1) / 2)) * t + i * .37) % 1) - 1 for i in range(n)) / n
def sq(f, t, w=.5): return np.where((f * t) % 1 < w, 1., -1.)
def put(bus, x, t, g=1., pan=0., send=0.):
    i = int(t * SR); x = np.asarray(x) * g
    if i < 0: x, i = x[-i:], 0
    x = x[:max(0, N - i)]; l, r = np.cos((pan + 1) * np.pi / 4), np.sin((pan + 1) * np.pi / 4)
    st = np.stack([x * l, x * r], 1); bus[i:i + len(x)] += st
    if send: wet[i:i + len(x)] += st * send

# ---- instruments, one per world
def pluck(f, d=.8, bright=.5, body=1.):
    p = int(SR / f); b = filt(rng.uniform(-1, 1, p), 1500 + 9000 * bright); n = int(d * SR); y = np.zeros(n + p); y[:p] = b
    for k in range(p, n + p, p):
        a = y[k - p:k]; m = min(p, n + p - k); y[k:k + m] = (.5 * (a + np.roll(a, 1)) * .994)[:m]
    return y[:n] * env(T(d), .001, d * .6) * 1.6
def whistle(f, d, f0=None):
    t = T(d); g = f if f0 is None else f + (f0 - f) * np.exp(-t * 22); g = g * (1 + .006 * np.sin(2 * np.pi * 5.5 * t) * np.minimum(t / .2, 1)); ph = 2 * np.pi * np.cumsum(g) / SR; return (np.sin(ph) + .25 * np.sin(2 * ph) + .1 * np.sin(3 * ph)) * env(t, .015, d, .5, .06)
def arp(f, d=.2): t = T(d); return filt(saw(f, t, 3, .01) + .5 * saw(f / 2, t), 900 + 4200 * 1) * env(t, .003, .11)
def marimba(f, d=.5): t = T(d); return (np.sin(2 * np.pi * f * t) + .35 * np.sin(2 * np.pi * f * 3.93 * t) * np.exp(-t * 30) + .12 * np.sin(2 * np.pi * f * 9.2 * t) * np.exp(-t * 60)) * env(t, .002, .16)
def chip(f, d=.25, w=.25): t = T(d); return sq(f * np.where(t < .03, 2, 1), t, w) * env(t, .001, .16) * .55
def harp(f, d=1.4): return pluck(f, d, .75) + .3 * np.sin(2 * np.pi * f * T(d)) * env(T(d), .003, .5)
def koto(f, d=1.2): t = T(d); return pluck(f * 1.0, d, .95) * (1 + .15 * np.sin(2 * np.pi * 6 * t))
def reed(f, d): t = T(d); return filt(sq(f, t, .42) + sq(f * 1.006, t, .5) + .5 * sq(f * 2.003, t, .5), [250, 3400], "band") * env(t, .03, d, .8, .06) * .5
def bell(f, d=2.4): t = T(d); return np.sin(2 * np.pi * f * t + 2.2 * np.exp(-t * 5) * np.sin(2 * np.pi * f * 3.51 * t)) * np.exp(-t * 2.2)
def braam(f, d=2.2): t = T(d); x = saw(f, t, 5, .008) + saw(f * 1.5, t, 3, .01) * .5 + saw(f / 2, t, 3) * .9; k = filt(x, 260) * .7 + filt(x, 1700) * np.exp(-t * 2.4) * .8; return np.tanh(k * 1.8) * env(t, .02, d * .55, .1, .3)
def stab(f, d=.17): t = T(d); return filt(saw(f, t, 4, .008), 1900) * env(t, .006, .08)
def pad(notes, d, cut=1500): t = T(d); x = sum(saw(hz(n), t, 5, .009) for n in notes) / len(notes); return filt(filt(x, cut), 120, "high") * np.minimum(t / min(.5, d / 3), 1) * np.minimum((d - t) / min(.5, d / 3), 1)
def choir(notes, d): t = T(d); x = sum(saw(hz(n) * (1 + .004 * np.sin(2 * np.pi * 5 * t + n)), t, 5, .008) for n in notes) / len(notes); return (filt(x, [550, 900], "band") + .7 * filt(x, [1000, 1400], "band") + .3 * filt(x, [2400, 3000], "band")) * np.minimum(t / .25, 1) * np.minimum((d - t) / .4, 1) * 1.8
def sub(f, d=.4, drop=0.): t = T(d); return np.tanh(1.6 * np.sin(2 * np.pi * np.cumsum(f * (1 + drop * np.exp(-t * 18))) / SR)) * env(t, .004, d * .7, .2, .04)
def kick(p=1.): t = T(.45); return np.sin(2 * np.pi * np.cumsum(46 + 150 * p * np.exp(-t * 34)) / SR) * np.exp(-t * 8) + .3 * filt(rng.standard_normal(len(t)), 3000, "high") * np.exp(-t * 350)
def clap(): t = T(.3); x = filt(rng.standard_normal(len(t)), [900, 5200], "band"); return x * (np.exp(-t * 20) + sum(np.exp(-((t - k) / .004) ** 2) for k in (0, .011, .022))) * .8
def snare(): t = T(.22); return filt(rng.standard_normal(len(t)), 1700, "high") * np.exp(-t * 24) * .7 + np.sin(2 * np.pi * 205 * t) * np.exp(-t * 30) * .6
def hat(o=False): t = T(.25 if o else .05); return filt(rng.standard_normal(len(t)), 7500, "high") * np.exp(-t * (14 if o else 80))
def taiko(v=1.): t = T(1.3); return (np.sin(2 * np.pi * np.cumsum(58 + 46 * np.exp(-t * 14)) / SR) * np.exp(-t * 3.6) + .4 * filt(rng.standard_normal(len(t)), 900) * np.exp(-t * 22)) * v
def boom(): t = T(3.2); return np.tanh(1.5 * np.sin(2 * np.pi * np.cumsum(30 + 60 * np.exp(-t * 5)) / SR)) * np.exp(-t * 1.5) + .35 * filt(rng.standard_normal(len(t)), 500) * np.exp(-t * 3)
def whoosh(d=.9, peak=.35, lo=300, hi=6000):
    t = T(d); x = rng.standard_normal(len(t)); k = np.where(t < peak, (t / peak) ** 2.2, np.exp(-(t - peak) * 6)); y = np.zeros(len(t)); B = 24
    for i in range(B):
        f = lo * (hi / lo) ** ((i + .5) / B); c = np.where(t < peak, t / peak, 1 - .5 * (t - peak) / (d - peak)); y += filt(x, [f * .85, f * 1.15], "band") * np.exp(-((i / B - c) * 5) ** 2)
    return y * k * 1.3
def riser(d): t = T(d); x = rng.standard_normal(len(t)); s = np.sin(2 * np.pi * np.cumsum(180 * 7 ** (t / d)) / SR); return (filt(x, 2500, "high") * .5 + s * .25 + saw(1, np.cumsum(90 * 4 ** (t / d)) / SR, 3) * .15) * (t / d) ** 2.4
def ping(f=1320): t = T(.5); return np.sin(2 * np.pi * f * t) * np.exp(-t * 12)

M = [62, 69, 67, 72]  # the motif: D A G C
INST = {"tactical": lambda m, d: stab(hz(m), .22) * 1.1 + stab(hz(m - 12), .22), "street": lambda m, d: whistle(hz(m + 12), d * 1.1, hz(m + 7)) * .55, "frontier": lambda m, d: pluck(hz(m), .9, .55) * 1.2 + pluck(hz(m - 12), .9, .3) * .7,
        "neon": lambda m, d: arp(hz(m + 12), .24) + arp(hz(m), .24), "blockworld": lambda m, d: marimba(hz(m + 12)) * 1.1, "retro": lambda m, d: chip(hz(m + 12)), "fantasy": lambda m, d: harp(hz(m + 12)) * .9, "inkblade": lambda m, d: koto(hz(m)) * 1.2,
        "blacktide": lambda m, d: reed(hz(m), d * .95), "ashlands": lambda m, d: np.tanh(pluck(hz(m - 12), .8, .8) * 4) * .5, "deeporbit": lambda m, d: bell(hz(m + 12), 1.2) * .6}
def motif(w, t, step=.25, g=.3, notes=M, send=.35):
    for i, m in enumerate(notes): put(music, INST[w](m, step), t + i * step, g, (-.35, .3, -.15, .4)[i % 4], send)

# ---- 0 to 2: the map everybody has. One dull line, a tyre hum, nothing else.
hum = filt(rng.standard_normal(int(2.4 * SR)), [60, 240], "band") * np.minimum(T(2.4) / .3, 1) * np.where(T(2.4) < 2, 1, np.exp(-(T(2.4) - 2) * 12)); put(music, hum, 0, .55)
for k in range(4): put(fx, ping(880) * .6, k * .5 + .02, .10, 0, .1)
put(fx, riser(.9), 1.1, .5, 0, .3)

# ---- fronts: every change of world is a wave with a floor under it
for t, w in TL["worlds"]:
    if t == 0: continue
    soft = 14 <= t < 22 or 46 <= t; put(fx, whoosh(.9, .30), t - .30, .30 if soft else .55, 0, .3)
    if not soft: put(drums, boom(), t, .34 if t not in (2, 44) else .75, 0, .15)

# ---- 2 to 5 tactical
put(music, braam(hz(26)), 2, .55, 0, .4)
for i in range(24):
    put(music, stab(hz(38 + (0, 0, 12, 0, 0, 7, 0, 5)[i % 8])), 2 + i * .125, .32 if i % 4 else .46, -.2 + .4 * (i % 2), .12)
    if i >= 8: put(drums, snare(), 2 + i * .125, (.24 if i % 8 == 0 else .07 + .04 * (i % 3 == 0)), .1, .08)
for b in (2, 3, 3.75, 4, 4.5): put(drums, taiko(), b, .5, 0, .2)
motif("tactical", 4, .25, .42)
# ---- 5 to 7 street
for b, n in ((5, 38), (5.375, 38), (5.75, 36), (6, 34), (6.375, 34), (6.75, 36)): put(music, sub(hz(n - 2 if n == 34 else n), .34, .3), b, .52)
for k in range(16): put(drums, hat(k % 8 == 6), 5 + k * .125, .10, .3)
for b in (5, 5.75, 6, 6.625): put(drums, kick(), b, .62)
for b in (5.5, 6.5): put(drums, clap(), b, .40, 0, .15)
motif("street", 5, .5, .34)
put(music, pad([62, 65, 69, 72], 2, 1100), 5, .16, 0, .3)
# ---- 7 to 9 neon
for k in range(16): put(music, arp(hz([50, 62, 57, 65, 62, 69, 65, 72][k % 8])), 7 + k * .125, .30, -.5 + (k % 8) / 7, .3)
for b in range(4): put(drums, kick(1.2), 7 + b * .5, .66); put(music, sub(hz(26 if b < 2 else 34), .22), 7.25 + b * .5, .5)
for b in (7.5, 8.5): put(drums, clap(), b, .36, 0, .3)
motif("neon", 8, .25, .24); put(fx, riser(1.2), 7.8, .42, 0, .4)
# ---- 9 to 12 the name: half time, each letter a bell, each world a hit
put(music, pad([38, 50, 57, 64, 69], 3.2, 1700), 9, .42, 0, .6); put(music, choir([62, 69, 74], 3.0), 9.2, .16, 0, .7)
for i, m in enumerate([62, 64, 69, 72, 74, 76, 81, 86]): put(music, bell(hz(m)), 9.5 + i * .0625, .16, -.7 + i * .2, .6)
for b, w in ((10, "tactical"), (10.5, "blockworld"), (11, "inkblade")): put(drums, taiko(), b, .62, 0, .3); motif(w, b, .125, .34)
put(fx, riser(1.0), 11.0, .4, 0, .3)
# ---- 12 to 22 the pulse that carries eight worlds
CH = {12: [38, 57, 62, 65], 14: [38, 57, 62, 65], 16: [34, 58, 62, 65], 18: [36, 55, 60, 64], 20: [41, 57, 60, 65], 21: [36, 55, 60, 64]}
def bed(a, b, g=1., clapon=True):
    for k in range(int((b - a) * 2)):
        t = a + k * .5; r = CH[max(c for c in CH if c <= t)] if a < 30 else FIN[max(c for c in FIN if c <= t)]
        put(drums, kick(1.1), t, .60 * g); put(music, sub(hz(r[0]), .20), t + .25, .44 * g); put(drums, hat(True), t + .25, .10 * g, .2)
        if clapon and k % 2: put(drums, clap(), t, .32 * g, 0, .18)
        for j in range(4): put(music, stab(hz(r[1 + (j + k) % 3])), t + j * .125, .15 * g, -.4 + .27 * j, .15)
bed(12, 22)
for c in (12, 14, 16, 18, 20): put(music, pad(CH[c][1:], 2.1, 1300), c, .20, 0, .3)
motif("tactical", 13, .25, .3)
for t, w in [(x, y) for x, y in TL["worlds"] if 14 <= x < 22]:
    step = .125 if w in ("retro", "neon") else .25; motif(w, t, step, .46 if w != "retro" else .30, M * (2 if step < .2 else 1), .4)
put(drums, taiko(), 20, .5, 0, .3); put(drums, taiko(), 21, .4, 0, .2)
# ---- 22 to 24 the turn comes and goes
put(music, pad([38, 57, 62], 2, 900), 22, .28, 0, .4)
for k in range(8): put(drums, hat(), 22 + k * .25, .12, .1, .1); put(fx, ping(1046 if k < 6 else 1320), 22 + k * .25, .05 + .012 * k, 0, .2)
put(fx, riser(1.4), 22.5, .36)
t = T(.7); sk = np.sin(2 * np.pi * np.cumsum(1500 * (1 - .5 * t / .7) * (1 + .05 * np.sin(2 * np.pi * 47 * t))) / SR); put(fx, filt(sk + .8 * rng.standard_normal(len(t)), [900, 3200], "band") * np.minimum(t / .05, 1) * np.exp(-t * 3.5), 23.72, .34, .1, .25)
# ---- 24 to 32 four characters, dry and close; a pizzicato that tiptoes
for t, w, n in ((24, "neon", 5), (25.5, "deeporbit", 8), (27.5, "blacktide", 10), (30, "retro", 8)):
    put(drums, taiko(), t, .42, 0, .3); put(music, INST[w](50, .4), t, .5, 0, .5); put(music, INST[w](49, .5), t + .25 - .125, .32, 0, .5)
    for k in range(1, n): put(music, pluck(hz([38, 45, 41, 44][k % 4]), .3, .25), t + k * .25, .30, -.2 + .4 * (k % 2), .1)
put(fx, chip(hz(74)) , 31.5, .2, 0, .3); put(fx, chip(hz(79)), 31.625, .2, 0, .3); put(fx, riser(.8), 31.25, .4)
# ---- 32 to 38 facts, one hit for every line
FIN = {32: [38, 57, 62, 65], 34: [34, 58, 62, 65], 36: [36, 55, 60, 64], 38: [38, 57, 62, 65], 40: [34, 58, 62, 65], 42: [36, 55, 60, 64], 43: [33, 57, 61, 64]}
bed(32, 37.5, .8)
for c in (32, 34, 36): put(music, pad(FIN[c][1:], 2.1, 1500), c, .24, 0, .3)
motif("frontier", 32, .25, .42); motif("neon", 34, .125, .28, M * 2); motif("neon", 35.25, .125, .24, M * 2)
for i, b in enumerate((36.5, 37, 37.5)): put(drums, taiko(), b, .5, 0, .2); put(music, INST["tactical"](62 + (0, 5, 10)[i], .3), b, .6, 0, .3)
put(fx, riser(1.3), 36.7, .5, 0, .3)
# ---- 38 to 44 the last run: everything, and the motif over the top, twice as long
bed(38, 43.5, 1.05); put(music, braam(hz(26), 1.8), 38, .42, 0, .3)
for c in (38, 40, 42, 43): put(music, pad(FIN[c][1:] + [FIN[c][1] + 12], 2.05 if c < 42 else 1.05, 2600), c, .34, 0, .4); put(music, choir([n + 12 for n in FIN[c][1:]], 2.05 if c < 42 else 1.05), c, .22, 0, .5)
for i, m in enumerate([74, 81, 79, 84, 82, 81, 79, 77, 76, 79, 81, 85]): put(music, (saw(hz(m), T(.5), 5, .012) * env(T(.5), .01, .4, .5, .06)), 38 + i * .5, .15, -.1 + .2 * (i % 2), .5)
for t, w in [(x, y) for x, y in TL["worlds"] if 38 <= x < 44]: motif(w, t, .125, .30)
for k in range(16): put(drums, snare(), 43 + k * .0625, .06 + .02 * k, 0, .15)
put(fx, riser(2.4), 41.6, .6, 0, .3)
# ---- 44 arrival: D major, then the four worlds each play one note of the motif and the app answers
for n, g in ((26, .7), (38, .45)): put(music, braam(hz(n), 3.2), 44, g, 0, .5)
put(music, pad([50, 57, 62, 66, 69, 76], 6.6, 2300), 44, .46, 0, .6); put(music, choir([62, 66, 69, 74], 5.5), 44, .24, 0, .7); put(drums, taiko(), 44, .9, 0, .4); put(drums, taiko(), 44.5, .5, 0, .3); put(drums, taiko(), 45, .7, 0, .4)
for i, (w, m) in enumerate((("frontier", 62), ("neon", 69), ("inkblade", 67), ("tactical", 74))): b = 46 + i; put(music, INST[w](m, .8), b, .62, 0, .7); put(music, bell(hz(m + 12)), b, .13, .2, .7); put(drums, taiko(), b, .34, 0, .3)
put(music, bell(hz(86), 2.5), 49.25, .10, .3, .8); put(music, bell(hz(81), 2.5), 49.125, .10, -.3, .8)

# ---- voices: the app's own recordings, trimmed at their pauses
gate = np.zeros(N)
for v in TL["voices"]:
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", str(SITE / f"static/voices/{v['voice']}-{v['line']}.mp3"), "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"], capture_output=True, check=True).stdout
    x = np.frombuffer(raw, np.float32).astype(float); x = x[:int(v.get("to", 99) * SR)].copy(); k = int(.05 * SR); x[-k:] *= np.linspace(1, 0, k)
    act = np.abs(x) > .02; x *= .115 / np.sqrt((x[act] ** 2).mean())
    put(voice, x, v["t"], 2.05, 0, .05); i = int(v["t"] * SR); gate[i:i + len(x)] = 1

# ---- room, ducking, master
ir_t = T(2.6); ir = np.stack([filt(rng.standard_normal(len(ir_t)), [220, 6500], "band") * np.exp(-ir_t * 2.7) for _ in range(2)], 1); ir /= np.sqrt((ir ** 2).sum(0)); room = np.stack([fftconvolve(wet[:, c], ir[:, c])[:N] for c in range(2)], 1)
duck = 1 - .68 * np.clip(fftconvolve(gate, np.hanning(int(.16 * SR)) / np.hanning(int(.16 * SR)).sum())[int(.05 * SR):int(.05 * SR) + N], 0, 1)
pump = np.ones(N)
for a, b in ((7, 9), (12, 22), (32, 37.5), (38, 43.5)):
    for k in range(int((b - a) * 2)): i = int((a + k * .5) * SR); n = int(.3 * SR); pump[i:i + n] = np.minimum(pump[i:i + n], 1 - .5 * np.exp(-np.arange(n) / SR * 13))
mix = (music * pump[:, None] + room * .55 * pump[:, None]) * duck[:, None] * .62 + drums * (.35 + .65 * duck)[:, None] * .66 + fx * duck[:, None] * .5 + voice
mix = np.stack([filt(mix[:, c], 28, "high") for c in range(2)], 1); t = np.arange(N) / SR; mix *= np.clip((DUR - t) / .8, 0, 1)[:, None]
mix = np.tanh(mix * .95) / .95
pcm = (mix[:DUR * SR] * 32767 * .5).clip(-32768, 32767).astype("<i2")
subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(SR), "-ac", "2", "-i", "-", str(OUT / "raw.wav")], input=pcm.tobytes(), check=True)
import re
m = subprocess.run(["ffmpeg", "-hide_banner", "-i", str(OUT / "raw.wav"), "-af", "ebur128=peak=true", "-f", "null", "-"], capture_output=True, text=True).stderr; I = float(re.findall(r"I:\s+(-?[\d.]+) LUFS", m)[-1])
for _ in range(4):
    g = globals().get("g", 0) + (-14.0 - I)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(OUT / "raw.wav"), "-af", f"volume={g}dB,aresample=192000,alimiter=limit=-1.8dB:level=false:attack=3:release=60,aresample=48000", str(OUT / "score.wav")], check=True)
    m = subprocess.run(["ffmpeg", "-hide_banner", "-i", str(OUT / "score.wav"), "-af", "ebur128=peak=true", "-f", "null", "-"], capture_output=True, text=True).stderr; I = float(re.findall(r"I:\s+(-?[\d.]+) LUFS", m)[-1]); P = float(re.findall(r"Peak:\s+(-?[\d.]+) dBFS", m)[-1])
print("LUFS", I, "true peak", P, "gain", round(g, 1))
# how far the voices stand above everything else while they speak
s = slice(None); bed_ = mix - voice; on = gate > 0; print("voice over music, dB:", round(20 * np.log10(np.sqrt((voice[on] ** 2).mean()) / np.sqrt((bed_[on] ** 2).mean())), 1))
