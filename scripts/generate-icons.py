#!/usr/bin/env python3
"""Builds the launcher icon layers from the ORIGINAL logo. The logo is only resampled (scaled and centred), never redrawn.
Source: app/src/main/res/drawable-nodpi/ic_launcher_foreground.webp (left untouched; CI hash-checks it).
Run from the repository root: python3 scripts/generate-icons.py   (needs Pillow and numpy)."""
import numpy as np
from PIL import Image, ImageDraw
RES = "app/src/main/res"
BG1, BG2 = (14, 106, 92), (6, 51, 46)   # #0E6A5C -> #06332E, matches drawable/ic_launcher_background.xml
S = 432                                  # adaptive layer canvas: 108dp at xxxhdpi
LOGO_SCALE = 0.93                        # keeps the logo's farthest point inside the 72dp window every launcher mask shows
LEGACY_WINDOW_DP = 80                    # part of the 108dp canvas shown on the legacy (pre-adaptive) icons

def resize(im, size):
    return im.convert("RGBa").resize(size, Image.LANCZOS).convert("RGBA")

src = Image.open(f"{RES}/drawable-nodpi/ic_launcher_foreground.webp").convert("RGBA")
box = src.getchannel("A").getbbox()
logo = src.crop(box)
f = LOGO_SCALE * S / src.width
logo = resize(logo, (round(logo.width * f), round(logo.height * f)))
fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
fg.alpha_composite(logo, ((S - logo.width) // 2, (S - logo.height) // 2))
fg.save(f"{RES}/drawable-nodpi/ic_launcher_fg_adaptive.png", optimize=True)

yy, xx = np.mgrid[0:S, 0:S]
t = ((xx + yy) / (2 * (S - 1)))[..., None]
bg = (np.array(BG1) + (np.array(BG2) - np.array(BG1)) * t).round().astype(np.uint8)
comp = Image.fromarray(bg, "RGB").convert("RGBA")
comp.alpha_composite(fg)
m = round(S * (108 - LEGACY_WINDOW_DP) / 2 / 108)
window = comp.crop((m, m, S - m, S - m)).convert("RGB")

def mask(d, circle):
    k = 8
    im = Image.new("L", (d * k, d * k), 0)
    dr = ImageDraw.Draw(im)
    if circle: dr.ellipse((0, 0, d * k - 1, d * k - 1), fill=255)
    else: dr.rounded_rectangle((0, 0, d * k - 1, d * k - 1), radius=round(0.22 * d * k), fill=255)
    return im.resize((d, d), Image.LANCZOS)

for dens, d in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    base = window.resize((d, d), Image.LANCZOS)
    for name, circle in (("ic_launcher", False), ("ic_launcher_round", True)):
        out = base.convert("RGBA"); out.putalpha(mask(d, circle))
        out.save(f"{RES}/mipmap-{dens}/{name}.png", optimize=True)
