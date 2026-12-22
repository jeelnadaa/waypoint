"""Renders the film: python film/render.py <material folder> <out folder> [--size 1920x1080] [--still t,t,...] [--from s --to s] [--jobs 3] [--n 10]

The material folder holds what is too big for the repository: foot/ and miss/ (the app's maps filmed with tools/footage), cut/ (app screens, layers.py), car/ (emulator pictures).
"""
import argparse, functools, http.server, os, subprocess, threading, time, sys
from pathlib import Path
from playwright.sync_api import sync_playwright

SITE = Path(__file__).resolve().parent.parent
ap = argparse.ArgumentParser(); ap.add_argument("material"); ap.add_argument("out"); ap.add_argument("--size", default="1920x1080"); ap.add_argument("--still"); ap.add_argument("--from", dest="a", type=float, default=0); ap.add_argument("--to", type=float)
ap.add_argument("--jobs", type=int, default=3); ap.add_argument("--n", type=int, default=10); ap.add_argument("--fps", type=int, default=60)
o = ap.parse_args(); W, H = map(int, o.size.split("x")); OUT = Path(o.out); OUT.mkdir(parents=True, exist_ok=True)

class Files(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass
    def translate_path(self, p):
        p = p.split("?")[0]
        if p.startswith(("/foot", "/miss", "/cut", "/car")): return o.material + p
        if p.startswith("/shots"): return str(SITE.parent / "app/src/test/screenshots" / p[7:])
        return str(SITE) + p

class Server(http.server.ThreadingHTTPServer): request_queue_size = 256; daemon_threads = True
srv = Server(("127.0.0.1", 0), Files); threading.Thread(target=srv.serve_forever, daemon=True).start()
if not os.environ.get("NO_BUILD"): subprocess.run("npx esbuild film/film.js --bundle --format=esm --outfile=film/out.js --log-level=error", shell=True, check=True, cwd=SITE)

def work(times, tag):
    with sync_playwright() as p:
        b = p.chromium.launch(channel="chromium", args=["--use-angle=vulkan", "--enable-gpu", "--ignore-gpu-blocklist"])
        g = b.new_page(viewport={"width": W, "height": H})
        g.on("pageerror", lambda e: print("ERR", e, flush=True)); g.on("console", lambda m: print(m.text[:900], flush=True) if m.type == "error" and "404" not in m.text else None)
        g.goto(f"http://127.0.0.1:{srv.server_address[1]}/film/film.html?n={o.n}"); g.wait_for_function("window.READY===true", timeout=90000)
        t0 = time.time()
        for k, (name, t) in enumerate(times):
            f = OUT / f"{name}.jpg"
            if not o.still and f.exists() and f.stat().st_size > 5000: continue
            g.evaluate("t=>render(t)", t); g.screenshot(path=str(f), type="jpeg", quality=96)
            if k % 200 == 199: print(tag, k + 1, len(times), round((time.time() - t0) / (k + 1), 2), "s/frame", flush=True)
        b.close()

if o.still: work([(f"s{float(t):06.2f}", float(t)) for t in o.still.split(",")], "still")
else:
    import json
    end = o.to or json.load(open(SITE / "film/timeline.json"))["duration"]
    fr = [(f"f{i:05d}", i / o.fps) for i in range(round(o.a * o.fps), round(end * o.fps))]; n = -(-len(fr) // o.jobs)
    ts = [threading.Thread(target=work, args=(fr[i * n:(i + 1) * n], i)) for i in range(o.jobs)]
    [t.start() for t in ts]; [t.join() for t in ts]; print("done", len(list(OUT.glob("f*.jpg"))))
