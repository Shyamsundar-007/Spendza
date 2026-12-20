#!/usr/bin/env python3
"""Inspects the real launcher icon resources (not assumptions): adaptive structure, opaque teal background,
transparent foreground, safe-zone fit, legacy icons, no white square or border. Also writes icon-preview/icon-preview.png.
Run from the repository root. Needs Pillow."""
import math, os, re, sys
from PIL import Image, ImageDraw

RES = "app/src/main/res"
failed = []

def check(ok, msg):
    print(("PASS  " if ok else "FAIL  ") + msg)
    if not ok: failed.append(msg)

def hexcolor(s):
    s = s.lstrip("#")
    return tuple(int(s[i:i + 2], 16) for i in range(0, len(s), 2))

# ---- adaptive structure and background layer
for n in ("ic_launcher", "ic_launcher_round"):
    x = open(f"{RES}/mipmap-anydpi-v26/{n}.xml").read()
    check("<adaptive-icon" in x and "@drawable/ic_launcher_background" in x and "@drawable/ic_launcher_fg_adaptive" in x, f"{n}.xml is an adaptive icon with background and foreground layers")
bgx = open(f"{RES}/drawable/ic_launcher_background.xml").read()
cols = re.findall(r'android:(?:start|end)Color="(#[0-9A-Fa-f]+)"', bgx)
check(len(cols) == 2 and all(len(c) == 9 and c[1:3].upper() == "FF" for c in cols), "background gradient colours are fully opaque (alpha FF)")
(b1, b2) = [hexcolor(c)[1:] for c in cols]
for c in (b1, b2):
    check(max(c) < 140 and c[1] > c[0] and c[1] >= c[2] * 0.9, f"background colour {c} is a dark teal/emerald, not white or black")

# ---- foreground layer
S = 432
fg = Image.open(f"{RES}/drawable-nodpi/ic_launcher_fg_adaptive.png").convert("RGBA")
check(fg.size == (S, S), "foreground is a 432x432 RGBA layer (108dp at xxxhdpi)")
px = fg.load()
ring = [(x, y) for x in range(S) for y in range(S) if min(x, y, S - 1 - x, S - 1 - y) < 0.12 * S]
check(all(px[x, y][3] == 0 for x, y in ring), "foreground is fully transparent in the outer 12% (no tile, no border)")
bbox = fg.getchannel("A").getbbox()
pts = [(x, y) for x in range(bbox[0], bbox[2]) for y in range(bbox[1], bbox[3]) if px[x, y][3] > 40]
rmax = max(math.hypot(x - S / 2, y - S / 2) for x, y in pts) / S
check(rmax <= 36 / 108 + 0.004, f"logo's farthest point is at {rmax:.3f} of the canvas, inside the 72dp visible window (0.333)")
cx, cy = (bbox[0] + bbox[2]) / 2, (bbox[1] + bbox[3]) / 2
check(abs(cx - S / 2) <= 0.02 * S and abs(cy - S / 2) <= 0.02 * S, f"logo is centred (offset {cx - S / 2:+.1f}, {cy - S / 2:+.1f} px)")
orig = Image.open(f"{RES}/drawable-nodpi/ic_launcher_foreground.webp").convert("RGBA")
ob = orig.getchannel("A").getbbox()
check(abs((bbox[2] - bbox[0]) / (bbox[3] - bbox[1]) - (ob[2] - ob[0]) / (ob[3] - ob[1])) < 0.01, "logo aspect ratio equals the original (scaled, not distorted)")
frac = (bbox[2] - bbox[0]) / S
check(0.5 <= frac <= 0.62, f"logo width is {frac * 100:.0f}% of the layer (prominent, within safe area)")

# ---- composite exactly like the generator, then look for any white outside the logo
yy_xx = [(x, y) for y in range(S) for x in range(S)]
def bgpix(x, y):
    t = (x + y) / (2 * (S - 1))
    return tuple(round(b1[i] + (b2[i] - b1[i]) * t) for i in range(3))
comp = Image.new("RGBA", (S, S))
cp = comp.load()
for x, y in yy_xx: cp[x, y] = bgpix(x, y) + (255,)
comp.alpha_composite(fg)
cp = comp.load()
bad = [(x, y) for x, y in ring if max(abs(cp[x, y][i] - bgpix(x, y)[i]) for i in range(3)) > 2]
check(not bad, "composited icon: the outer ring is pure background gradient (no white square or border)")

# ---- legacy icons
for dens, d in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    for n, circle in (("ic_launcher", False), ("ic_launcher_round", True)):
        im = Image.open(f"{RES}/mipmap-{dens}/{n}.png")
        p = im.load()
        ok = im.mode == "RGBA" and im.size == (d, d)
        ok &= p[0, 0][3] == 0 and p[d - 1, d - 1][3] == 0
        e = max(2, round(0.04 * d))
        probes = [(d // 2, e), (e, d // 2), (d - 1 - e, d // 2), (d // 2, d - 1 - e)] if circle else [(e, d // 2), (d - 1 - e, d // 2), (d // 2, e), (d // 2, d - 1 - e)]
        for (x, y) in probes:
            r, g, b, a = p[x, y]
            ok &= a == 255 and max(r, g, b) < 140 and g > r
        edge_white = [1 for x in range(d) for y in range(d) if p[x, y][3] > 200 and min(x, y, d - 1 - x, d - 1 - y) <= e and min(p[x, y][:3]) > 200]
        ok &= not edge_white
        check(ok, f"{dens} {n}.png: {d}px RGBA, transparent outside the {'circle' if circle else 'rounded square'}, opaque teal edge, no white border")

# ---- preview sheet for humans
os.makedirs("icon-preview", exist_ok=True)
def masked(size, shape):
    c = comp.resize((size, size), Image.LANCZOS)
    k = 4
    m = Image.new("L", (size * k, size * k), 0); dr = ImageDraw.Draw(m)
    box = (0, 0, size * k - 1, size * k - 1)
    if shape == "circle": dr.ellipse(box, fill=255)
    else: dr.rounded_rectangle(box, radius=round({"square": 0.22, "squircle": 0.34}[shape] * size * k), fill=255)
    c.putalpha(m.resize((size, size), Image.LANCZOS)); return c
cell = 216
sheet = Image.new("RGBA", (cell * 6, cell * 3), (255, 255, 255, 255))
for row, bgc in enumerate([(255, 255, 255, 255), (24, 24, 24, 255), (120, 130, 140, 255)]):
    Image.Image.paste(sheet, Image.new("RGBA", (cell * 6, cell), bgc), (0, row * cell))
    tiles = [masked(180, s) for s in ("circle", "squircle", "square")]
    tiles += [Image.open(f"{RES}/mipmap-xxxhdpi/ic_launcher.png").convert("RGBA"), Image.open(f"{RES}/mipmap-xxxhdpi/ic_launcher_round.png").convert("RGBA"), Image.open(f"{RES}/mipmap-xxhdpi/ic_launcher.png").convert("RGBA").resize((96, 96))]
    for i, t in enumerate(tiles):
        sheet.alpha_composite(t, (i * cell + (cell - t.width) // 2, row * cell + (cell - t.height) // 2))
sheet.convert("RGB").save("icon-preview/icon-preview.png")
print("wrote icon-preview/icon-preview.png (circle, squircle, rounded square, legacy square, legacy round, legacy 144px on white, dark and grey)")
sys.exit(1 if failed else 0)
