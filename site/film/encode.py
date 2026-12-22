"""Frames + score -> the films the site serves: python film/encode.py <work folder>

Work folder: f169/ and f916/ (every frame), c169/ and c916/ (frames rendered again, used instead), audio/score.wav.
Writes <work>/master-16x9.mp4 and master-9x16.mp4 (for upload elsewhere) and static/media/film-*.{mp4,webp}, film.vtt, film.srt.
Cloudflare serves static files up to 25 MiB, which sets the bit rate.
"""
import json, os, subprocess, sys
from pathlib import Path

W = Path(sys.argv[1]); SITE = Path(__file__).resolve().parent.parent; OUT = SITE / "static/media"; OUT.mkdir(parents=True, exist_ok=True)
T = json.load(open(SITE / "film/timeline.json", encoding="utf-8")); N = round(T["duration"] * 60)
ready = lambda f: f.exists() and f.stat().st_size < 25 * 2**20 and f.stat().st_mtime > (W / master).stat().st_mtime
run = lambda *a: subprocess.run(["ffmpeg", "-v", "error", "-y", *map(str, a)], check=True, cwd=W)

for shape, name in (("169", "16x9"), ("916", "9x16")):
    lines = ["ffconcat version 1.0"]
    for i in range(N):
        f = f"c{shape}/f{i:05d}.jpg" if (W / f"c{shape}/f{i:05d}.jpg").exists() else f"f{shape}/f{i:05d}.jpg"
        assert (W / f).exists(), f
        lines += [f"file {f}", "option framerate 60", f"duration {1/60:.8f}"]
    (W / f"{shape}.ffconcat").write_text("\n".join(lines))
    src = ["-f", "concat", "-safe", "0", "-i", f"{shape}.ffconcat", "-i", "audio/score.wav"]
    color = ["-vf", "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p", "-r", "60", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv"]
    master = f"master-{name}.mp4"
    newest = max(p.stat().st_mtime for d in (f"f{shape}", f"c{shape}") for p in (W / d).glob("*.jpg"))
    if not (W / master).exists() or (W / master).stat().st_mtime < newest: run(*src, *color, "-c:v", "libx264", "-preset", "slow", "-crf", "15", "-c:a", "aac", "-b:a", "320k", "-movflags", "+faststart", "-t", T["duration"], master)
    for n in () if ready(OUT / f"film-{name}.mp4") else (1, 2):
        run("-i", master, "-c:v", "libx264", "-preset", "slower", "-profile:v", "high", "-b:v", "3600k", "-maxrate", "9M", "-bufsize", "14M", "-g", "120", "-pass:v", n, "-passlogfile:v", f"p{shape}",
            *(["-an", "-f", "null", os.devnull] if n == 1 else ["-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart", OUT / f"film-{name}.mp4"]))
    f = OUT / f"film-{name}.mp4"; print(f.name, round(f.stat().st_size / 2**20, 2), "MiB"); assert f.stat().st_size < 25 * 2**20
    run("-ss", T.get("poster", 10.6), "-i", master, "-frames:v", "1", "-c:v", "libwebp", "-quality", "82", OUT / f"film-{name}.webp")

def at(t, sep): h, r = divmod(t, 3600); m, s = divmod(r, 60); return f"{int(h):02d}:{int(m):02d}:{int(s):02d}{sep}{round(s % 1 * 1000):03d}"
def length(v): return v.get("to") or float(subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", SITE / f"static/voices/{v['voice']}-{v['line']}.mp3"], capture_output=True, text=True, check=True).stdout)
cues = [(0.0, 1.9, "[A plain synth pulse]"), (9.0, 11.9, "[The tune passes between instruments]")] + [(v["t"], v["t"] + max(1.2, length(v)) + 0.15, f"{v['voice'].capitalize()}: {v['text']}") for v in T["voices"]]
cues.sort()
(OUT / "film.vtt").write_text("WEBVTT\n\n" + "\n\n".join(f"{at(a, '.')} --> {at(b, '.')}\n{t}" for a, b, t in cues) + "\n", encoding="utf-8", newline="\n")
(OUT / "film.srt").write_text("\n\n".join(f"{i}\n{at(a, ',')} --> {at(b, ',')}\n{t}" for i, (a, b, t) in enumerate(cues, 1)) + "\n", encoding="utf-8", newline="\n")
print("captions", len(cues))
