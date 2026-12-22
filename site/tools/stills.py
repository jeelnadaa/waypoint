"""The still picture of every world, for browsers without WebGL: python tools/stills.py <address of the running site>"""
import sys, io
from pathlib import Path
from PIL import Image
from playwright.sync_api import sync_playwright
OUT = Path(__file__).resolve().parent.parent / "static/media"
with sync_playwright() as p:
    b = p.chromium.launch(channel="chromium", args=["--use-angle=vulkan", "--enable-gpu", "--ignore-gpu-blocklist"])
    g = b.new_page(viewport={"width": 1600, "height": 900}, reduced_motion="reduce")
    for w in ["tactical", "street", "frontier", "neon", "blockworld", "retro", "fantasy", "ashlands", "inkblade", "deeporbit", "blacktide"]:
        g.goto(f"{sys.argv[1]}/?world={w}")
        while not g.evaluate("document.documentElement.classList.contains('live')"): g.wait_for_timeout(50)
        g.evaluate("document.querySelectorAll('header,main,.dial,.said,footer').forEach(e=>{e.style.visibility='hidden'})"); g.wait_for_timeout(1500)
        Image.open(io.BytesIO(g.screenshot())).convert("RGB").save(OUT / f"still-{w}.webp", quality=72, method=6)
    b.close()
