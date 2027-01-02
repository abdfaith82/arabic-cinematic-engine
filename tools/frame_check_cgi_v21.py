#!/usr/bin/env python3
"""Frame-check mirror for the v2.1 CGI realism round.

Renders the v2.0 scene mirror, then applies the v2.1 layer the
Kotlin painters now draw (directional grade, warm/cool split,
haze, vignette, deterministic grain, per-scene texture overlays)
plus a PIL forge approximating CgiPainter v2.1, so every scene
can be eyeballed enlarged before delivery. This is an inspection
mirror, not the phone render; labels on boards say so.
Also measures local frame cost (mirror render + grade) and
prints it for the export-estimate calibration note.
Usage: frame_check_cgi_v21.py OUT_DIR
"""
import math, os, sys, time, random
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import frame_check_cgi_v20 as v20
from PIL import Image, ImageDraw, ImageFont, ImageFilter

W, H = 360, 640
FONT = os.path.expanduser(
    "~/workspace/projects/arabic-cinematic-engine/app/src/main/"
    "assets/fonts/NotoKufiArabic-Bold.ttf")

def hash01(seed):
    h = (seed * 1103515245 + 12345) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    h ^= h >> 16
    return (h & 0xFFFF) / 65535.0

_VIG_CACHE = {}

def grade(img, tod="SUNSET", frame=72, grain_n=520, grain_a=7):
    w, h = img.size
    img = img.convert("RGBA")
    # directional wash + warm/cool split + haze (numpy-free, small)
    # build the grade overlay small and upscale (smooth + fast)
    sw, sh = 90, 160
    overlay = Image.new("RGBA", (sw, sh), (0, 0, 0, 0))
    px = overlay.load()
    for y in range(sh):
        fy = y / sh
        for x in range(sw):
            fx = x / sw
            warm = max(0.0, 1 - math.hypot(fx - 0.82, fy - 0.16) / 1.05)
            cool = max(0.0, (fy - 0.55) / 0.45)
            haze = 0.0
            if 0.34 < fy < 0.68:
                haze = math.sin((fy - 0.34) / 0.34 * math.pi)
            r = int(255 * warm * 0.13 + 216 * haze * 0.10)
            g = int(166 * warm * 0.13 + 222 * haze * 0.10)
            b = int(88 * warm * 0.13 + 96 * cool * 0.15 + 235 * haze * 0.10)
            a = int(min(70, 34 * warm + 38 * cool + 34 * haze +
                        26 * (fx * 0.4 + (1 - fy) * 0.3)))
            px[x, y] = (r, g, b, a)
    overlay = overlay.resize((w, h), Image.BILINEAR)
    img.alpha_composite(overlay)
    grain_layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(grain_layer)
    # deterministic grain (own layer so alpha truly blends)
    cell = max(1, int(w / 420))
    for i in range(grain_n):
        gx = hash01(frame * 100003 + i * 37) * w
        gy = hash01(frame * 99991 + i * 53 + 7) * h
        v = hash01(frame * 7919 + i * 104729)
        col = (255, 255, 255) if v > 0.5 else (0, 0, 0)
        a = int(grain_a * (0.35 + 0.65 * abs(v - 0.5) * 2))
        d.rectangle([gx, gy, gx + cell, gy + cell], fill=col + (a,))
    img.alpha_composite(grain_layer)
    # vignette: cached small mask, upscaled (fast + smooth)
    key = (w, h)
    if key not in _VIG_CACHE:
        mask = Image.new("L", (90, 160), 0)
        md = ImageDraw.Draw(mask)
        md.ellipse([-40, -35, 130, 195], fill=255)
        mask = mask.resize((w, h), Image.BILINEAR)
        mask = mask.filter(ImageFilter.GaussianBlur(max(4, w * 0.06)))
        _VIG_CACHE[key] = Image.eval(mask, lambda v: 255 - v)
    dark = Image.new("RGBA", (w, h), (0, 0, 0, 118))
    img.paste(dark, (0, 0), _VIG_CACHE[key])
    return img.convert("RGB")

def texture_overlay(img, scene, tod):
    """Screen-space approximation of v2.1 per-scene textures."""
    d = ImageDraw.Draw(img, "RGBA")
    w, h = img.size
    if scene == "SEA":
        for i in range(26):  # glitter + foam flecks
            x = hash01(i * 41) * w; y = h * (0.52 + hash01(i * 67) * 0.42)
            ln = 8 + hash01(i * 13) * 22
            col = (255, 196, 107) if tod != "NIGHT" else (220, 232, 248)
            d.line([x - ln, y, x + ln, y], fill=col + (110,), width=2)
    elif scene == "MOUNTAIN":
        for i in range(18):  # strata inside peaks + river reflections
            f = 0.15 + (i % 6) * 0.13
            px = w * (0.22 + (i // 6) * 0.28)
            y = h * (0.52 - f * 0.34)
            half = w * 0.16 * (1 - f)
            d.line([px - half, y, px + half * 0.6, y + 5],
                   fill=(40, 52, 66, 90), width=2)
            x = w * (0.3 + hash01(i * 43) * 0.3); ry = h * (0.62 + hash01(i * 59) * 0.3)
            d.line([x - 14, ry, x + 14, ry], fill=(223, 242, 250, 120), width=2)
    elif scene == "CITY":
        for i in range(40):  # glass reflections + wet road
            x = hash01(i * 31) * w; y = h * (0.2 + hash01(i * 47) * 0.45)
            d.line([x, y, x + 7, y - 14], fill=(255, 255, 255, 64), width=2)
            if tod != "DAY":
                rx = hash01(i * 53) * w; ry = h * (0.72 + hash01(i * 61) * 0.24)
                d.line([rx, ry, rx + 3, ry + 18], fill=(255, 196, 107, 44), width=3)
    elif scene == "FOREST":
        for i in range(90):  # leaf clusters
            x = hash01(i * 37) * w; y = h * (0.42 + hash01(i * 53) * 0.30)
            r = 4 + hash01(i * 19) * 8
            col = (124, 201, 126) if i % 3 == 0 else (46, 107, 62)
            d.ellipse([x - r, y - r * 0.8, x + r, y + r * 0.8],
                      fill=col + (84,))
        for i in range(40):  # grass
            x = hash01(i * 41) * w; y = h * (0.78 + hash01(i * 67) * 0.18)
            d.line([x, y, x + 3, y - 12], fill=(85, 168, 94, 170), width=2)
    elif scene == "DESERT":
        for row in range(9):  # sand ripples
            y = h * (0.66 + row * 0.036)
            for i in range(7):
                x = i * w / 7 + 14 * math.sin(row * 1.7 + i)
                d.line([x, y, x + 34, y + 3], fill=(150, 105, 58, 120), width=2)
                d.line([x, y + 4, x + 34, y + 7], fill=(255, 232, 180, 110), width=2)
    elif scene == "SKY":
        for i in range(30):  # cloud lit puffs
            x = hash01(i * 37) * w; y = h * (0.12 + hash01(i * 53) * 0.6)
            r = 6 + hash01(i * 19) * 11
            d.ellipse([x - r, y - r * 0.55, x + r, y + r * 0.55],
                      fill=(255, 255, 255, 42))
    elif scene == "CASTLE":
        for row in range(7):  # stone courses
            y = h * (0.34 + row * 0.055)
            d.line([w * 0.12, y, w * 0.88, y], fill=(70, 60, 48, 130), width=2)
            for c in range(6):
                x = w * (0.16 + c * 0.13) + (10 if row % 2 else 0)
                d.line([x, y, x, y + h * 0.055], fill=(70, 60, 48, 110), width=2)
        for i in range(8):  # cracks/stains
            x = hash01(i * 43) * w; y = h * (0.36 + hash01(i * 29) * 0.3)
            d.line([x, y, x + 6, y + 26], fill=(50, 42, 34, 150), width=2)
    return img

def forge(detailed=True, t=2.6):
    """PIL approximation of CgiPainter forge (before=flat, after=v2.1)."""
    img = Image.new("RGB", (W, H), (58, 43, 74))
    d = ImageDraw.Draw(img, "RGBA")
    for y in range(H):  # wall gradient
        f = y / H
        d.line([0, y, W, y], fill=(int(92 + 30 * f), int(68 + 18 * f),
                                   int(52 + 8 * f)))
    # stone courses
    for row in range(11):
        y = 60 + row * 34
        d.line([0, y, W, y], fill=(70, 54, 40), width=2)
        for c in range(6):
            x = c * 64 + (32 if row % 2 else 0)
            d.line([x, y, x, y + 34], fill=(70, 54, 40), width=2)
            if detailed:
                tint = 0.88 + 0.24 * hash01(row * 71 + c * 37)
                d.rectangle([x + 2, y + 2, x + 60, y + 32],
                            fill=(int(122 * tint), int(92 * tint),
                                  int(68 * tint), 90))
    if detailed:
        for i in range(6):  # cracks
            x = hash01(i * 43) * W; y = 90 + hash01(i * 29) * 200
            for k in range(4):
                nx = x + (hash01(i * 17 + k * 7) - 0.5) * 22
                d.line([x, y, nx, y + 26], fill=(45, 34, 24, 190), width=2)
                x, y = nx, y + 26
    # beams + grain
    for bx in (40, 140, 240, 325):
        d.rectangle([bx, 0, bx + 26, 92], fill=(74, 50, 30))
        if detailed:
            for g in range(3):
                d.line([bx + 5 + g * 8, 0, bx + 8 + g * 8, 92],
                       fill=(48, 32, 18), width=2)
            d.ellipse([bx + 9, 44, bx + 19, 54], fill=(42, 28, 14))
    d.rectangle([0, 86, W, 108], fill=(62, 42, 26))
    # window + shaft
    d.rectangle([22, 130, 96, 252], fill=(255, 176, 102))
    d.line([59, 130, 59, 252], fill=(62, 42, 26), width=5)
    d.line([22, 191, 96, 191], fill=(62, 42, 26), width=5)
    if detailed:
        d.polygon([(26, 250), (92, 250), (190, 520), (90, 520)],
                  fill=(255, 190, 110, 42))
        for i in range(26):
            x = 40 + hash01(i * 37) * 120; y = 250 + hash01(i * 53) * 240
            d.ellipse([x, y, x + 3, y + 3], fill=(255, 242, 200, 130))
    # floor tiles + fire reflection
    d.rectangle([0, 500, W, H], fill=(96, 76, 56))
    for i in range(6):
        d.line([i * 72 - 30, 500, i * 52, H], fill=(62, 48, 36), width=3)
    for i in range(4):
        y = 528 + i * 34
        d.line([0, y, W, y], fill=(62, 48, 36), width=3)
    if detailed:
        for i in range(9):
            y = 512 + i * 15; x = 205 + hash01(i * 43) * 110
            d.line([x - 26, y, x + 26, y], fill=(255, 154, 58, 92 - i * 8),
                   width=4)
    # forge body + fire
    d.rectangle([238, 300, 348, 500], fill=(116, 96, 76))
    d.rectangle([258, 218, 330, 320], fill=(102, 86, 68))
    if detailed:
        for row in range(6):
            y = 312 + row * 32
            d.line([240, y, 346, y], fill=(76, 62, 48), width=2)
        d.ellipse([272, 300, 318, 340], fill=(18, 10, 5, 78))
    d.polygon([(262, 500), (326, 500), (326, 408), (294, 384), (262, 408)],
              fill=(24, 12, 5))
    flick = 0.9 + 0.1 * math.sin(t * 11)
    for i in range(7):
        fx = 270 + i * 8; fh = (52 + 20 * math.sin(t * 9 + i * 2.4)) * flick
        d.polygon([(fx - 8, 492), (fx + 8, 492), (fx, 492 - fh)],
                  fill=(255, 122, 26, 225))
        if detailed:
            d.polygon([(fx - 4, 492), (fx + 4, 492), (fx, 492 - fh * 0.62)],
                      fill=(255, 242, 176, 235))
    for i in range(10):
        x = 268 + (i % 5) * 12; y = 482 + (i // 5) * 10
        d.ellipse([x, y, x + 11, y + 9], fill=(255, 150, 44))
    if detailed:
        for i in range(24):  # embers
            cyc = (t * 0.55 + hash01(i * 31)) % 1
            x = 268 + hash01(i * 47) * 52; y = 488 - cyc * 150
            d.ellipse([x, y, x + 3, y + 3],
                      fill=(255, 190, 70, int(215 * (1 - cyc))))
    # table + barrel
    d.rectangle([8, 392, 108, 406], fill=(112, 78, 44))
    d.rectangle([18, 406, 32, 500], fill=(86, 60, 32))
    d.rectangle([84, 406, 98, 500], fill=(86, 60, 32))
    d.rectangle([312, 470, 356, 566], fill=(102, 70, 40))
    if detailed:
        for i in range(5):
            x = 318 + i * 9
            d.line([x, 474, x, 562], fill=(66, 44, 24), width=2)
        d.line([312, 502, 356, 502], fill=(52, 52, 60), width=5)
    # anvil on stump + glowing iron
    d.ellipse([128, 548, 252, 578], fill=(0, 0, 0, 96))  # layered-ish shadow
    if detailed:
        d.ellipse([112, 540, 268, 586], fill=(0, 0, 0, 44))
        d.ellipse([148, 554, 232, 574], fill=(0, 0, 0, 120))
    d.rectangle([158, 462, 222, 556], fill=(102, 72, 42))
    if detailed:
        for i in range(4):
            x = 168 + i * 15
            d.line([x, 468, x + 3, 550], fill=(66, 44, 24), width=2)
    d.rectangle([166, 420, 214, 464], fill=(58, 64, 74))
    d.rectangle([138, 396, 244, 424], fill=(82, 90, 102))
    d.polygon([(244, 400), (282, 410), (244, 420)], fill=(100, 108, 124))
    if detailed:
        d.line([140, 398, 242, 398], fill=(210, 220, 232), width=3)
        for i in range(7):
            x = 148 + hash01(i * 37) * 84
            d.line([x, 410, x + 14, 406], fill=(216, 222, 232, 160), width=2)
    for i in range(5):  # iron segments
        heat = 1 - abs(i - 2) * 0.16
        d.rectangle([150 + i * 20, 384, 170 + i * 20, 397],
                    fill=(int(255 * heat), int(150 * heat + 40), 34))
    # blacksmith
    d.ellipse([44, 548, 168, 578], fill=(0, 0, 0, 100))
    if detailed:
        d.ellipse([30, 540, 182, 586], fill=(0, 0, 0, 46))
    skin = (226, 168, 124); shirt = (128, 72, 48); pants = (48, 60, 76)
    apron = (92, 68, 46)
    d.line([104, 430, 82, 500], fill=pants, width=24)   # legs
    d.line([82, 500, 66, 556], fill=pants, width=20)
    d.line([112, 430, 138, 498], fill=pants, width=24)
    d.line([138, 498, 150, 554], fill=pants, width=20)
    d.rectangle([44, 550, 84, 564], fill=(42, 30, 22))
    d.rectangle([136, 548, 176, 562], fill=(42, 30, 22))
    d.line([108, 432, 122, 336], fill=shirt, width=46)  # torso
    d.polygon([(132, 330), (150, 344), (140, 500), (104, 492)],
              fill=apron)  # apron
    if detailed:
        for i in range(9):  # stitches
            f = i / 8
            d.ellipse([134 - f * 2, 338 + f * 8, 138 - f * 2, 342 + f * 8],
                      fill=(216, 185, 138))
            d.ellipse([108 + f * 30, 488 + f * 8, 112 + f * 30, 492 + f * 8],
                      fill=(216, 185, 138))
        for f in (-1, 0, 1):  # folds
            d.line([136 + f * 8, 348, 126 + f * 12, 486],
                   fill=(64, 46, 30, 170), width=3)
        d.rectangle([116, 430, 140, 468], fill=(78, 58, 40))  # pocket
    # arms: right raised with hammer, left tongs
    d.line([124, 344, 168, 300], fill=shirt, width=22)
    d.line([168, 300, 196, 252], fill=skin, width=17)
    d.line([120, 350, 146, 404], fill=shirt, width=20)
    d.line([146, 404, 158, 392], fill=skin, width=15)
    d.line([158, 392, 152, 388], fill=(42, 46, 54), width=5)  # tongs
    d.ellipse([186, 240, 208, 262], fill=skin)  # grip hand
    if detailed:
        for f in range(4):  # fingers wrapping handle
            x = 190 + f * 5
            d.line([x, 242, x + 3, 260], fill=(214, 156, 112), width=4)
    # hammer (raised) + blur ghosts
    if detailed:
        for g in (1, 2):
            d.line([196 - g * 12, 252 - g * 16, 238 - g * 16, 196 - g * 22],
                   fill=(150, 106, 58, 70 - g * 22), width=9)
            d.rectangle([222 - g * 16, 172 - g * 22, 262 - g * 16,
                         196 - g * 22], fill=(72, 78, 90, 80 - g * 24))
    d.line([196, 252, 240, 196], fill=(150, 106, 58), width=10)
    d.rectangle([224, 172, 266, 198], fill=(72, 78, 90))
    d.rectangle([256, 170, 268, 200], fill=(102, 110, 124))
    if detailed:
        for i in range(5):
            y = 176 + i * 5
            d.line([258, y, 266, y + 3], fill=(216, 222, 232), width=2)
    # head, beard, headband
    d.ellipse([104, 268, 156, 322], fill=skin)
    d.polygon([(112, 300), (150, 296), (142, 356), (116, 344)],
              fill=(54, 40, 28))
    if detailed:
        for i in range(11):  # beard strands
            x = 114 + i * 3.4
            d.line([x, 302, x + 3, 348 - abs(i - 5) * 3],
                   fill=(74, 56, 38) if i % 2 else (40, 30, 20), width=3)
        d.ellipse([118, 300, 138, 316], fill=(206, 150, 108, 110))  # cheek
        d.ellipse([108, 292, 120, 306], fill=(214, 156, 112))  # ear
    d.rectangle([102, 272, 158, 288], fill=(168, 54, 40))
    if detailed:
        d.ellipse([96, 274, 110, 290], fill=(168, 54, 40))  # knot
        d.line([100, 288, 92, 330], fill=(146, 48, 36), width=7)
    d.ellipse([140, 292, 148, 300], fill=(24, 18, 14))  # eye
    if detailed:
        d.ellipse([143, 293, 146, 296], fill=(255, 255, 255))
    d.line([134, 286, 150, 284], fill=(54, 40, 28), width=4)  # brow
    d.ellipse([148, 296, 160, 308], fill=skin)  # nose
    # sparks
    rnd = random.Random(7)
    for i in range(46 if detailed else 26):
        x = 196 + rnd.uniform(-70, 90); y = 386 + rnd.uniform(-66, 30)
        d.line([x, y, x + rnd.uniform(-9, 9), y + rnd.uniform(-9, 9)],
               fill=(255, 214, 110, 230), width=2)
    if detailed:
        img = grade(img, "SUNSET", frame=int(t * 24))
    return img

def label(img, text, sub=""):
    w, h = img.size
    bar = 64 if sub else 44
    out = Image.new("RGB", (w, h + bar), (18, 18, 22))
    out.paste(img, (0, bar))
    d = ImageDraw.Draw(out)
    f1 = ImageFont.truetype(FONT, 21)
    d.text((w / 2, 6), text, font=f1, fill=(255, 213, 79),
           anchor="ma", direction="rtl")
    if sub:
        f2 = ImageFont.truetype(FONT, 15)
        d.text((w / 2, 36), sub, font=f2, fill=(200, 208, 224),
               anchor="ma", direction="rtl")
    return out

def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "frame-check-v21"
    os.makedirs(out, exist_ok=True)
    cases = [
        ("sea-ship-sunset", v20.Plan("SEA", "ship", "SUNSET")),
        ("sea-boat-day", v20.Plan("SEA", "boat", "DAY")),
        ("mountain-river-day", v20.Plan("MOUNTAIN", "river", "DAY")),
        ("mountain-waterfall-sunset", v20.Plan("MOUNTAIN", "waterfall", "SUNSET")),
        ("city-car-night", v20.Plan("CITY", "car", "NIGHT")),
        ("city-walker-sunset", v20.Plan("CITY", "walker", "SUNSET")),
        ("forest-deer-day", v20.Plan("FOREST", "deer", "DAY")),
        ("forest-fox-night", v20.Plan("FOREST", "fox", "NIGHT")),
        ("desert-caravan-sunset", v20.Plan("DESERT", "caravan", "SUNSET")),
        ("desert-camel-day", v20.Plan("DESERT", "camel", "DAY")),
        ("sky-dove-day", v20.Plan("SKY", "dove", "DAY")),
        ("sky-plane-sunset", v20.Plan("SKY", "plane", "SUNSET")),
        ("castle-guard-sunset", v20.Plan("CASTLE", "guard", "SUNSET")),
        ("castle-knight-night", v20.Plan("CASTLE", "knight", "NIGHT")),
        ("sea-close", v20.Plan("SEA", "ship", "DAY", "CLOSE")),
        ("city-wide", v20.Plan("CITY", "car", "DAY", "WIDE")),
    ]
    frames = []
    times = []
    for name, plan in cases:
        for frac in (0.18, 0.5, 0.85):
            t0 = time.perf_counter()
            img = v20.render(plan, plan.dur * frac).convert("RGB")
            img = texture_overlay(img, plan.scene, plan.tod)
            img = grade(img, plan.tod, frame=int(plan.dur * frac * 24))
            times.append((time.perf_counter() - t0) * 1000)
            img.save(os.path.join(out, f"{name}-{int(frac*100)}.png"))
            if frac == 0.5:
                frames.append((name, img))
        print(name, "ok")
    sheet = Image.new("RGB", (W * 4, H * 4), (20, 20, 20))
    for i, (name, img) in enumerate(frames):
        sheet.paste(img, ((i % 4) * W, (i // 4) * H))
    sheet.save(os.path.join(out, "contact-sheet.png"))
    # forge before/after + original board
    before = forge(detailed=False)
    after = forge(detailed=True)
    before.save(os.path.join(out, "forge-before.png"))
    after.save(os.path.join(out, "forge-after.png"))
    orig_path = os.path.expanduser(
        "~/workspace/projects/cgi-blacksmith-sample-abd/blender/"
        "vhigher2-final/frames/f0027.png")
    orig = Image.open(orig_path).convert("RGB").resize((W, H))
    board = Image.new("RGB", (W * 3, H + 64), (18, 18, 22))
    board.paste(label(before, "جناح قبل الإصدار السابق",
                      "مرآة فحص تقريبية، مش لقطة هاتف"), (0, 0))
    board.paste(label(after, "جناح بعد جولة الواقعية",
                      "مرآة فحص تقريبية للخامات والإضاءة الجديدة"), (W, 0))
    board.paste(label(orig, "الأصلي النهائي",
                      "إطار فعلي من الأصلي، مش مساوٍ إله"),
                (W * 2, 0))
    board.save(os.path.join(out, "comparison-board.png"))
    # frame cost measurement: mirror render+grade, repeated
    reps = []
    for _ in range(12):
        t0 = time.perf_counter()
        img = v20.render(v20.Plan("SEA", "ship", "SUNSET"), 3.0).convert("RGB")
        img = texture_overlay(img, "SEA", "SUNSET")
        img = grade(img, "SUNSET", frame=72)
        reps.append((time.perf_counter() - t0) * 1000)
    reps.sort()
    med = reps[len(reps) // 2]
    print(f"FRAME_COST mirror 360x640 median_ms={med:.1f} "
          f"min={reps[0]:.1f} max={reps[-1]:.1f} n={len(reps)}")
    print(f"FRAME_COST all-scenes mean_ms={sum(times)/len(times):.1f} n={len(times)}")
    # estimate illustration with the measured mirror frame
    for q, (ew, eh, det, enc) in {
            "FAST 720x1280": (720, 1280, 1.0, 6),
            "HIGH 1080x1920": (1080, 1920, 1.9, 14)}.items():
        ms = med * (ew * eh) / (360 * 640) * det + enc
        print(f"ESTIMATE {q}: {ms:.0f} ms/frame, 6s/144f = "
              f"{144 * ms / 1000 + 1.2:.1f}s (mirror-based illustration)")
    print("sheet", sheet.size, "board", board.size)

if __name__ == "__main__":
    main()
