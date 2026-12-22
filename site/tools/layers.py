"""Cuts the app's screens out of their background: python site/tools/layers.py <folder with *-black.png and *-white.png> <out folder>

Drawn once on black and once on white (SiteLayers.kt), so the exact transparency of every pixel can be worked out.
"""
import pathlib
import sys

import numpy as np
from PIL import Image

src, out = map(pathlib.Path, sys.argv[1:3])
out.mkdir(parents=True, exist_ok=True)
for black in sorted(src.glob("*-black.png")):
    b = np.asarray(Image.open(black).convert("RGB"), dtype=np.float32) / 255
    w = np.asarray(Image.open(str(black).replace("-black", "-white")).convert("RGB"), dtype=np.float32) / 255
    alpha = np.clip(1 - (w - b).mean(axis=2), 0, 1)
    color = np.where(alpha[..., None] > 0.003, b / np.maximum(alpha[..., None], 0.003), 0)
    rgba = np.dstack([np.clip(color, 0, 1), alpha])
    Image.fromarray((rgba * 255 + 0.5).astype(np.uint8), "RGBA").save(out / f"{black.stem[:-6]}.webp", quality=90, method=6)
print(len(list(out.glob("*.webp"))), "layers")
