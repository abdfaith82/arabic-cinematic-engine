#!/usr/bin/env python3
"""Frame check mirror for CgiScenesPainter.kt (v2.0).

Same projection, depth sort, coordinates and colours as the Kotlin
painter, rendered with PIL so every scene can be eyeballed enlarged
before delivery (no local Android build; CI builds the APK).
Usage: frame_check_cgi_v20.py OUT_DIR
"""
import math, os, sys
from PIL import Image, ImageDraw

W, H = 360, 640

def rgb(c):
    return ((c >> 16) & 255, (c >> 8) & 255, c & 255)

def shade(c, f):
    r, g, b = rgb(c)
    return (min(255, int(r * f)) << 16) | (min(255, int(g * f)) << 8) | min(255, int(b * f))

def mix(c1, c2, t):
    t = max(0.0, min(1.0, t))
    a, b = rgb(c1), rgb(c2)
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))

class Plan:
    def __init__(self, scene, variant="", tod="SUNSET", camera="DOLLY", dur=6.0):
        self.scene, self.variant, self.tod, self.camera, self.dur = scene, variant, tod, camera, dur

def hero_x(plan, t):
    p = max(0.0, min(1.0, t / plan.dur))
    return {
        "SEA": -0.25 + 0.5 * p, "MOUNTAIN": 0.95,
        "CITY": (-1.2 + 2.4 * p) if plan.variant == "walker" else (-1.25 + 2.5 * p),
        "FOREST": -1.05 + 2.1 * p,
        "DESERT": (-0.95 + 0.85 * p) if plan.variant == "caravan" else (-1.45 + 1.3 * p),
        "SKY": -1.2 + 2.4 * p, "CASTLE": -1.05 + 2.1 * p,
    }[plan.scene]

class R:
    def __init__(self, plan, t):
        self.plan, self.t = plan, t
        self.progress = max(0.0, min(1.0, t / plan.dur))
        de = self.progress ** 2 * (3 - 2 * self.progress)
        self.cam_z = {"WIDE": 9.8, "CLOSE": 5.4}.get(plan.camera, 9.4 - 2.9 * de)
        hx = hero_x(plan, t)
        self.target_x = {"WIDE": 0.0, "CLOSE": hx * 0.72}.get(plan.camera, hx * (0.25 + 0.35 * de))
        self.target_y = 1.85 if plan.scene == "SKY" else 1.35 if plan.scene == "CITY" else 1.22
        self.yaw = -0.06 + 0.04 * math.sin(t * 0.3)
        self.focal = H * 1.45
        self.ambient = {"DAY": 1.06, "SUNSET": 0.94, "NIGHT": 0.74}[plan.tod]
        self.img = Image.new("RGBA", (W, H), (0, 0, 0, 255))
        self.items = []

    def project(self, p):
        x, y, z = p
        dx, dz = x - self.target_x, z + 0.30
        rx = dx * math.cos(self.yaw) - dz * math.sin(self.yaw)
        rz = dx * math.sin(self.yaw) + dz * math.cos(self.yaw)
        depth = max(0.6, self.cam_z - rz)
        scale = self.focal / depth
        return (W * 0.5 + rx * scale, H * 0.60 - (y - self.target_y) * scale, depth, scale)

    def _add(self, depth, fn):
        self.items.append((depth, fn))

    def poly(self, pts, color, alpha=255):
        pp = [self.project(p) for p in pts]
        depth = sum(p[2] for p in pp) / len(pp)
        xy = [(p[0], p[1]) for p in pp]
        col = rgb(color) + (alpha,)
        self._add(depth, lambda d: d.polygon(xy, fill=col))

    def box(self, c, sx, sy, sz, color, light=1.0):
        x0, x1 = c[0] - sx/2, c[0] + sx/2
        y0, y1 = c[1] - sy/2, c[1] + sy/2
        z0, z1 = c[2] - sz/2, c[2] + sz/2
        a = self.ambient * light
        self.poly([(x0,y0,z1),(x1,y0,z1),(x1,y1,z1),(x0,y1,z1)], shade(color, a*0.92))
        self.poly([(x0,y1,z1),(x1,y1,z1),(x1,y1,z0),(x0,y1,z0)], shade(color, a*1.14))
        self.poly([(x1,y0,z1),(x1,y0,z0),(x1,y1,z0),(x1,y1,z1)], shade(color, a*0.64))
        self.poly([(x0,y0,z0),(x0,y0,z1),(x0,y1,z1),(x0,y1,z0)], shade(color, a*0.74))

    def capsule(self, a, b, radius, color, alpha=255):
        pa, pb = self.project(a), self.project(b)
        depth = (pa[2] + pb[2]) / 2
        width = max(2, int(radius * 2 * pa[3]))
        col = rgb(color) + (alpha,)
        def draw(d):
            d.line([pa[:2], pb[:2]], fill=col, width=width)
            for p in (pa, pb):
                r = width / 2
                d.ellipse([p[0]-r, p[1]-r, p[0]+r, p[1]+r], fill=col)
        self._add(depth, draw)

    def disc(self, c, radius, color, alpha=255, ry=1.0):
        p = self.project(c)
        col = rgb(color) + (alpha,)
        box = [p[0]-radius*p[3], p[1]-radius*ry*p[3], p[0]+radius*p[3], p[1]+radius*ry*p[3]]
        self._add(p[2], lambda d: d.ellipse(box, fill=col))

    def shadow(self, c, rx, rz, alpha, ground_y=0.015):
        p = self.project((c[0], ground_y, c[2]))
        box = [p[0]-rx*p[3], p[1]-rz*p[3]*0.42, p[0]+rx*p[3], p[1]+rz*p[3]*0.42]
        self._add(p[2] + 0.4, lambda d: d.ellipse(box, fill=(0,0,0,alpha)))

    def sky(self, top, bottom):
        d = ImageDraw.Draw(self.img)
        for y in range(H):
            d.line([(0, y), (W, y)], fill=mix(top, bottom, y / H) + (255,))

    def flush(self):
        for depth, fn in sorted(self.items, key=lambda i: -i[0]):
            overlay = Image.new("RGBA", (W, H), (0,0,0,0))
            fn(ImageDraw.Draw(overlay))
            self.img.alpha_composite(overlay)
        self.items = []
        return self.img.convert("RGB")

# ---------- shared pieces (mirror of Kotlin) ----------

def sky_colors(r):
    return {"DAY": (0x7EC3EE, 0xDFF2FA), "SUNSET": (0x4A3568, 0xFF9A5C),
            "NIGHT": (0x0D1730, 0x24304E)}[r.plan.tod]

def sun_moon_stars(r, sx, sy):
    if r.plan.tod == "DAY":
        r.disc((sx, sy, -3.2), 0.34, 0xFFE9A0, 110); r.disc((sx, sy, -3.2), 0.24, 0xFFD94A)
    elif r.plan.tod == "SUNSET":
        r.disc((sx, sy-0.55, -3.2), 0.46, 0xFF8A3A, 110); r.disc((sx, sy-0.55, -3.2), 0.34, 0xFFA64A)
    else:
        for i in range(42):
            x = -2.6 + (i*37 % 100)/100*5.2; y = 2.0 + (i*53 % 100)/100*1.9
            tw = 0.6 + 0.4*math.sin(r.t*2.4 + i*1.3)
            r.disc((x, y, -3.3), 0.022, 0xF2F4FF, int(150+90*tw))
        r.disc((sx, sy, -3.2), 0.22, 0xF4F0DC); r.disc((sx+0.10, sy+0.05, -3.15), 0.19, 0x16223E)

def cloud(r, x, y, z, s):
    drift = ((x + r.t*0.07 + 3.4) % 6.8) - 3.4
    color = {"DAY": 0xFFFFFF, "SUNSET": 0xF2C4B0, "NIGHT": 0x3A4664}[r.plan.tod]
    r.disc((drift, y, z), 0.34*s, color, 225, 0.55)
    r.disc((drift+0.30*s, y-0.05*s, z), 0.26*s, color, 225, 0.55)
    r.disc((drift-0.30*s, y-0.06*s, z), 0.24*s, color, 225, 0.55)

def ground(r, color, horizon_z=-3.0):
    r.poly([(-4.2,0,3.4),(4.2,0,3.4),(4.2,0,horizon_z),(-4.2,0,horizon_z)], shade(color, r.ambient))
    r.poly([(-4.2,-0.9,3.4),(4.2,-0.9,3.4),(4.2,0,3.4),(-4.2,0,3.4)], shade(color, r.ambient*0.92))

def pine(r, x, z, s, phase):
    sway = 0.03*s*math.sin(r.t*1.1+phase)
    r.capsule((x,0,z),(x+sway*0.4,0.55*s,z),0.055*s,shade(0x5E3F22,r.ambient))
    for i in range(3):
        base_y = (0.42+i*0.42)*s; half = (0.46-i*0.11)*s
        tip_x = x + sway*(0.6+i*0.3)
        r.poly([(x-half,base_y,z),(x+half,base_y,z),(tip_x,base_y+0.62*s,z)],
               shade(0x2E6B3E if i%2==0 else 0x3A7D4A, r.ambient))

def round_tree(r, x, z, s, phase):
    sway = 0.04*s*math.sin(r.t+phase)
    trunk = shade(0x6B4A2C, r.ambient)
    r.capsule((x,0,z),(x+sway*0.5,0.85*s,z),0.07*s,trunk)
    r.capsule((x+sway*0.5,0.7*s,z),(x-0.3*s+sway,1.15*s,z),0.04*s,trunk)
    r.capsule((x+sway*0.5,0.75*s,z),(x+0.32*s+sway,1.2*s,z),0.04*s,trunk)
    r.disc((x+sway,1.45*s,z),0.52*s,shade(0x3E8A4A,r.ambient),255,0.88)
    r.disc((x-0.38*s+sway,1.2*s,z+0.05),0.36*s,shade(0x55A85E,r.ambient),255,0.88)
    r.disc((x+0.40*s+sway,1.25*s,z+0.05),0.38*s,shade(0x55A85E,r.ambient),255,0.88)
    r.disc((x+0.1*s+sway,1.62*s,z+0.08),0.34*s,shade(0x6FC273,r.ambient),255,0.88)

def bird(r, x, y, z, s, phase):
    flap = math.sin(r.t*7+phase)*0.10*s
    color = shade(0x2E3444, max(0.55, r.ambient))
    r.capsule((x-0.22*s,y+flap,z),(x,y,z),0.018*s,color)
    r.capsule((x,y,z),(x+0.22*s,y+flap,z),0.018*s,color)

def person(r, x, base_y, z, s, phase, shirt, pants, skin, hat=None, backpack=None, arm_reach=0.0):
    swing = math.sin(phase); bob = abs(math.cos(phase))*0.035*s
    hip = (x, base_y+0.82*s+bob, z); chest = (x+0.04*s, base_y+1.28*s+bob, z)
    head = (x+0.07*s, base_y+1.52*s+bob, z)
    shirt_c, pants_c, skin_c = shade(shirt,r.ambient), shade(pants,r.ambient), shade(skin,r.ambient)
    for side, sign, sf in [(0.07,1,1.0),(-0.07,-1,0.82)]:
        foot_x = x + swing*sign*0.30*s
        lift = max(0.0, math.cos(phase)*sign)*0.10*s
        foot = (foot_x, base_y+0.03*s+lift, z+side*s)
        knee = ((hip[0]+foot_x)/2+0.07*s, base_y+0.44*s+lift*0.5, z+side*s)
        r.capsule((hip[0],hip[1],z+side*s), knee, 0.075*s, shade(pants_c,sf))
        r.capsule(knee, foot, 0.058*s, shade(pants_c,sf))
        r.box((foot[0]+0.06*s, foot[1]-0.01*s, foot[2]), 0.20*s,0.06*s,0.09*s, shade(0x2E2118,r.ambient))
    if backpack is not None:
        r.box((x-0.16*s, base_y+1.10*s+bob, z), 0.17*s,0.40*s,0.27*s, backpack)
    r.capsule(hip, chest, 0.155*s, shirt_c)
    for side, sign, sf in [(0.10,-1,1.0),(-0.10,1,0.85)]:
        shoulder = (chest[0], chest[1]-0.03*s, z+side*s)
        if arm_reach != 0 and side > 0:
            hand = (x+arm_reach*s, base_y+1.02*s+bob, z+side*s)
        else:
            hand = (x+swing*sign*0.24*s, base_y+0.86*s+bob, z+side*s)
        elbow = ((shoulder[0]+hand[0])/2-0.05*s, (shoulder[1]+hand[1])/2, z+side*s)
        r.capsule(shoulder, elbow, 0.060*s, shade(shirt_c,sf))
        r.capsule(elbow, hand, 0.047*s, shade(skin_c,sf))
        r.disc(hand, 0.052*s, shade(skin_c,sf))
    r.disc(head, 0.145*s, skin_c)
    r.disc((head[0]-0.02*s, head[1]+0.055*s, z+0.03*s), 0.135*s,
           shade(hat if hat is not None else 0x3A2A1E, r.ambient), 255, 0.72)
    if hat is not None:
        r.capsule((head[0]+0.02*s,head[1]+0.09*s,z+0.05*s),
                  (head[0]+0.24*s,head[1]+0.07*s,z+0.05*s),0.028*s,shade(hat,r.ambient))
    r.disc((head[0]+0.13*s,head[1]-0.01*s,z+0.06*s),0.030*s,skin_c)
    r.disc((head[0]+0.085*s,head[1]+0.03*s,z+0.10*s),0.016*s,0x1A1410)

# ---------- scenes ----------
def draw_sea(r):
    top, bottom = sky_colors(r); r.sky(top, bottom)
    sun_moon_stars(r, 1.55, 3.05); cloud(r,-1.6,3.15,-3.0,1); cloud(r,0.7,3.45,-3.1,0.8)
    r.poly([(-4.2,0.62,-2.9),(-2.2,1.35,-2.9),(-0.9,0.62,-2.9)], shade(0x4A6B5E,r.ambient))
    r.poly([(1.6,0.62,-2.9),(3.1,1.15,-2.9),(4.2,0.62,-2.9)], shade(0x55755F,r.ambient))
    sea = {"DAY":0x1E7FA8,"SUNSET":0x2E5E8A,"NIGHT":0x16324E}[r.plan.tod]
    r.poly([(-4.2,0.62,0.8),(4.2,0.62,0.8),(4.2,0.62,-2.9),(-4.2,0.62,-2.9)], shade(sea,r.ambient))
    r.poly([(-4.2,0.62,6.0),(4.2,0.62,6.0),(4.2,0.62,0.8),(-4.2,0.62,0.8)], shade(sea,r.ambient*0.96))
    if r.plan.tod != "NIGHT":
        for i in range(8):
            gz=-2.2+i*0.55; gx=1.35+0.14*math.sin(r.t*2.2+i*1.9); gw=0.16+i*0.045
            r.capsule((gx-gw,0.64,gz),(gx+gw,0.64,gz),0.020,0xFFC46B,150)
    for row in range(6):
        wz=-2.1+row*0.78
        for i in range(7):
            wx=-2.7+i*0.9+((r.t*0.35+row*0.37)%0.9)
            lift=0.03*math.sin(r.t*2.4+i*1.7+row)
            r.capsule((wx-0.20,0.65+lift,wz),(wx+0.20,0.65+lift,wz),0.022,shade(0xDFF4FA,r.ambient),190)
    hx=hero_x(r.plan,r.t)
    bob=0.055*math.sin(2*math.pi*r.t/1.6); roll=0.05*math.sin(2*math.pi*r.t/1.6+0.8)
    r.shadow((hx,0,0.1),0.95,0.5,70,0.63)
    if r.plan.variant=="boat": draw_boat(r,hx,bob,roll)
    else: draw_ship(r,hx,bob,roll)
    for i in range(4):
        fx=-2.4+i*1.6+0.25*math.sin(r.t*1.3+i*2)
        r.disc((fx,0.26,2.3),0.85,shade(sea,r.ambient*1.22),205,0.36)
        r.capsule((fx-0.5,0.62,2.3),(fx+0.5,0.62,2.3),0.03,shade(0xDFF4FA,r.ambient),200)
    bird(r,-1.3+0.25*math.sin(r.t*0.5),2.85,-1.6,1,0)
    bird(r,1.15+0.2*math.cos(r.t*0.4),3.15,-1.9,0.8,2.1)
    bird(r,-0.4,3.3,-2.2,0.65,4)

def draw_ship(r,hx,bob,roll):
    hull_y=0.86+bob
    r.poly([(hx-0.95,hull_y+0.30-roll,0.28),(hx+0.95,hull_y+0.38+roll,0.28),
            (hx+0.68,hull_y-0.22+roll,0.28),(hx-0.62,hull_y-0.22-roll,0.28)], shade(0x7A4A28,r.ambient))
    r.poly([(hx-0.95,hull_y+0.30-roll,0.28),(hx+0.95,hull_y+0.38+roll,0.28),
            (hx+0.90,hull_y+0.20+roll,0.28),(hx-0.88,hull_y+0.13-roll,0.28)], shade(0xB03A2A,r.ambient))
    r.box((hx-0.55,hull_y+0.42,0),0.42,0.30,0.5,0x5E3820)
    mast_top=(hx+0.08,hull_y+1.95,0)
    r.capsule((hx+0.08,hull_y+0.25,0),mast_top,0.035,shade(0x5E3820,r.ambient))
    flutter=0.10*math.sin(r.t*3.2)
    r.poly([(hx+0.12,hull_y+1.88,0.02),(hx+0.12,hull_y+0.55,0.02),
            (hx+0.78+flutter,hull_y+0.62,0.02)], shade(0xF6EFE0,r.ambient))
    r.poly([(hx+0.04,hull_y+1.70,-0.02),(hx-0.55-flutter,hull_y+0.70,-0.02),
            (hx+0.04,hull_y+0.60,-0.02)], shade(0xEADFC8,r.ambient))
    fw=0.05*math.sin(r.t*6)
    r.poly([mast_top,(mast_top[0]+0.34,mast_top[1]+0.05+fw,0),
            (mast_top[0],mast_top[1]-0.16,0)], shade(0xB03A2A,r.ambient))
    person(r,hx-0.28,hull_y+0.28,0.30,0.62,0.6+0.25*math.sin(r.t*1.6),
           0xF0E6D2,0x2E4A6B,0xE8B088,hat=0xB03A2A,arm_reach=0.55)
    r.capsule((hx+0.06,hull_y+0.92,0.30),(hx+0.08,hull_y+1.85,0.05),0.014,shade(0x8A6A44,r.ambient))
    for i in range(4):
        wx=hx+0.85+i*0.22
        r.capsule((wx-0.14,0.65,0.35+i*0.05),(wx+0.14,0.65,0.35+i*0.05),0.025,
                  shade(0xFFFFFF,r.ambient),210-i*40)

def draw_boat(r,hx,bob,roll):
    hull_y=0.78+bob
    r.poly([(hx-0.78,hull_y+0.26-roll,0.25),(hx+0.82,hull_y+0.34+roll,0.25),
            (hx+0.55,hull_y-0.18+roll,0.25),(hx-0.50,hull_y-0.18-roll,0.25)], shade(0x8A5A33,r.ambient))
    r.poly([(hx-0.78,hull_y+0.26-roll,0.25),(hx+0.82,hull_y+0.34+roll,0.25),
            (hx+0.76,hull_y+0.16+roll,0.25),(hx-0.72,hull_y+0.09-roll,0.25)], shade(0xF0E6D2,r.ambient))
    rock=0.10*math.sin(2*math.pi*r.t/1.6+0.5); seat_y=hull_y+0.30
    hip=(hx-0.05,seat_y+0.28,0.28); chest=(hx+0.02+rock,seat_y+0.72,0.28)
    head=(hx+0.05+rock,seat_y+0.96,0.28)
    r.capsule(hip,(hx+0.22,seat_y+0.22,0.34),0.065,shade(0x33404F,r.ambient))
    r.capsule((hx+0.22,seat_y+0.22,0.34),(hx+0.40,seat_y+0.02,0.34),0.052,shade(0x33404F,r.ambient))
    r.capsule(hip,chest,0.14,shade(0xD98A2B,r.ambient))
    hand=(hx+0.34+rock*1.6,seat_y+0.48,0.42)
    r.capsule(chest,hand,0.055,shade(0xE8B088,r.ambient))
    r.disc(head,0.135,shade(0xE8B088,r.ambient))
    r.disc((head[0],head[1]+0.07,0.30),0.15,shade(0xE8C86B,r.ambient),255,0.45)
    blade=(hx+0.72+rock*2.2,0.60,0.55)
    r.capsule(hand,blade,0.028,shade(0x8A5A33,r.ambient))
    r.disc((blade[0],0.63,0.55),0.16,shade(0xFFFFFF,r.ambient),150,0.35)
    r.box((hx-0.48,hull_y+0.32,0.2),0.34,0.24,0.34,0x9A6A3A)
    r.capsule((hx+0.72,hull_y+0.30,0.2),(hx+0.72,hull_y+0.72,0.2),0.022,shade(0x5E3820,r.ambient))
    r.disc((hx+0.72,hull_y+0.80,0.2),0.075,
           shade(0xFFE9A0,r.ambient) if r.plan.tod=="DAY" else 0xFFB84A)

def draw_mountain(r):
    top,bottom=sky_colors(r); r.sky(top,bottom)
    sun_moon_stars(r,-1.6,3.2); cloud(r,1.2,3.3,-3.0,0.9); cloud(r,-0.6,3.55,-3.1,0.7)
    for px,ph,pc in [(-2.5,2.9,0x5E7086),(-0.7,3.5,0x6B7F96),(1.1,3.1,0x5E7086),(2.7,2.6,0x52667C)]:
        r.poly([(px-1.35,0.55,-2.9),(px+1.35,0.55,-2.9),(px,ph,-2.9)], shade(pc,r.ambient))
        r.poly([(px-0.34,ph-0.62,-2.88),(px+0.34,ph-0.62,-2.88),(px,ph,-2.88)], shade(0xF4F8FC,r.ambient))
        r.poly([(px,ph,-2.87),(px+1.35,0.55,-2.87),(px+0.15,0.55,-2.87)], shade(pc,r.ambient*0.78))
    r.poly([(-4.2,0,-2.95),(4.2,0,-2.95),(4.2,0.72,-2.95),(-4.2,0.72,-2.95)],shade(0x5E8A52,r.ambient))
    ground(r,0x4E7D46)
    r.poly([(-4.2,0,2.2),(-1.7,0,-2.6),(-4.2,0,-2.6)], shade(0x416B3C,r.ambient))
    r.poly([(4.2,0,2.2),(4.2,0,-2.6),(1.9,0,-2.6)], shade(0x416B3C,r.ambient))
    if r.plan.variant=="waterfall":
        r.box((-1.30,1.05,-2.35),0.95,2.1,0.7,0x6B7280)
        r.box((-1.30,2.2,-2.35),1.1,0.25,0.8,0x4E7D46)
        for i in range(5):
            fx=-1.48+i*0.09; sh=0.5+0.5*math.sin(r.t*9+i*1.8)
            col=mix(0x7FC4E8,0xFFFFFF,sh)
            r.capsule((fx,2.05,-1.95),(fx,0.12,-1.80),0.045,(col[0]<<16)|(col[1]<<8)|col[2],215)
        for i in range(4):
            mx=-1.45+i*0.12+0.05*math.sin(r.t*2+i)
            r.disc((mx,0.16+0.05*math.sin(r.t*3+i*2),-1.7),0.17,0xFFFFFF,110,0.55)
    river={"DAY":0x3E9BC4,"SUNSET":0x4A7FA8,"NIGHT":0x24486B}[r.plan.tod]
    left,right=[],[]
    for i in range(9):
        f=i/8; z=-2.6+f*5.6; cxr=0.55*math.sin(f*4.2)-0.15; half=0.16+f*0.55
        left.append((cxr-half,0.02,z)); right.append((cxr+half,0.02,z))
    r.poly(left+right[::-1], shade(river,r.ambient))
    for i in range(10):
        f=((i/10)+r.t*0.14)%1; z=-2.4+f*5.2
        cxr=0.55*math.sin((z+2.6)/5.6*4.2)-0.15+0.18*math.sin(i*2.7)
        r.capsule((cxr,0.04,z),(cxr,0.04,z+0.35),0.022,shade(0xEAF6FC,r.ambient),200)
    for i in range(8):
        f=i/7; z=-2.0+f*4.4; cxr=0.55*math.sin((z+2.6)/5.6*4.2)-0.15; half=0.28+f*0.55
        r.disc((cxr-half-0.12,0.05,z),0.11+f*0.08,shade(0x8A8F96,r.ambient),255,0.6)
        r.disc((cxr+half+0.14,0.05,z+0.3),0.09+f*0.07,shade(0x7A7F86,r.ambient),255,0.6)
    pine(r,-2.0,-1.6,1.15,0); pine(r,-1.55,-0.6,0.95,1.4); pine(r,-2.3,0.6,1.3,2.6)
    pine(r,2.05,-1.4,1.05,0.8); pine(r,1.7,-0.2,0.85,2.0); pine(r,2.35,0.9,1.25,3.4)
    r.poly([(0.75,0.015,3.2),(1.55,0.015,3.2),(1.15,0.015,-2.4),(0.55,0.015,-2.4)],
           shade(0x9A7B52,r.ambient))
    hx=hero_x(r.plan,r.t); hz=-1.1+2.3*r.progress
    r.shadow((hx,0,hz),0.42,0.3,80)
    person(r,hx,0,hz,0.92,r.t*6.4,0x2E7D8A,0x4A3A2A,0xE8B088,hat=0xD98A2B,backpack=0xB03A2A)
    bird(r,0.9+0.3*math.sin(r.t*0.45),3.0,-2.0,0.8,1); bird(r,-1.1,3.35,-2.3,0.6,3)

def draw_car(r,x,z,s,color,flip):
    d=-1 if flip else 1; bounce=0.012*math.sin(r.t*14)*s; body_y=0.42*s+bounce
    r.shadow((x,0,z),0.85*s,0.4*s,90,0.02)
    r.box((x,body_y,z),1.55*s,0.42*s,0.62*s,color)
    r.box((x-d*0.08*s,body_y+0.36*s,z),0.82*s,0.36*s,0.56*s,color)
    r.poly([(x-d*0.42*s,body_y+0.24*s,z+0.29*s),(x+d*0.26*s,body_y+0.24*s,z+0.29*s),
            (x+d*0.18*s,body_y+0.50*s,z+0.29*s),(x-d*0.36*s,body_y+0.50*s,z+0.29*s)],
           shade(0xBFE0F2,max(0.7,r.ambient)))
    r.disc((x-d*0.05*s,body_y+0.38*s,z+0.30*s),0.10*s,shade(0x8A5A3A,r.ambient))
    hx2=x+d*0.79*s
    if r.plan.tod!="DAY":
        r.poly([(hx2,body_y+0.05*s,z+0.2*s),(hx2+d*1.1*s,body_y-0.22*s,z+0.2*s),
                (hx2+d*1.1*s,body_y+0.28*s,z+0.2*s)],0xFFE9A0,60)
    r.disc((hx2,body_y+0.05*s,z+0.22*s),0.07*s,0xFFE9A0)
    r.disc((x-d*0.79*s,body_y+0.05*s,z+0.22*s),0.055*s,0xE83A2A)
    for wx in (x-0.52*s,x+0.52*s):
        wy=0.21*s
        r.disc((wx,wy,z+0.32*s),0.21*s,shade(0x1E222A,r.ambient))
        r.disc((wx,wy,z+0.33*s),0.10*s,shade(0xB8BEC8,r.ambient))
        ang=d*r.t*7
        for k in range(3):
            a=ang+k*math.pi/3
            r.capsule((wx-0.17*s*math.cos(a),wy-0.17*s*math.sin(a),z+0.34*s),
                      (wx+0.17*s*math.cos(a),wy+0.17*s*math.sin(a),z+0.34*s),
                      0.022*s,shade(0x8A8F96,r.ambient))

def draw_city(r):
    top,bottom=sky_colors(r); r.sky(top,bottom)
    sun_moon_stars(r,1.7,3.35); cloud(r,-1.4,3.5,-3.0,0.8)
    buildings=[(-2.45,2.5,0x6B5A6E),(-1.55,3.3,0x54627E),(-0.55,2.7,0x7A5C4A),
               (0.45,3.6,0x4E5E78),(1.45,2.9,0x6E5A4E),(2.4,3.4,0x5A4E6E)]
    for index,(bx,bh,bc) in enumerate(buildings):
        r.box((bx,bh/2,-1.9),0.92,bh,0.8,bc)
        r.box((bx,bh+0.06,-1.9),1.0,0.12,0.88,shade(bc,0.75))
        for row_i in range(int(bh/0.42)):
            for col_i in range(3):
                wx=bx-0.28+col_i*0.28; wy=0.45+row_i*0.42
                lit=(index*7+row_i*3+col_i*5)%3!=0
                wc=shade(0xBFE0F2,r.ambient) if r.plan.tod=="DAY" else (0xFFC46B if lit else shade(0x2E3A4E,r.ambient))
                r.poly([(wx-0.085,wy-0.11,-1.48),(wx+0.085,wy-0.11,-1.48),
                        (wx+0.085,wy+0.11,-1.48),(wx-0.085,wy+0.11,-1.48)],wc)
    ground(r,0x3E434C)
    r.poly([(-4.2,0.03,3.4),(4.2,0.03,3.4),(4.2,0.03,1.15),(-4.2,0.03,1.15)],shade(0x8A8F96,r.ambient))
    r.poly([(-4.2,0.025,-0.85),(4.2,0.025,-0.85),(4.2,0.025,-1.45),(-4.2,0.025,-1.45)],shade(0x7A7F86,r.ambient))
    for i in range(8):
        dx=-3.2+i*0.95-((r.t*1.4)%0.95)
        r.poly([(dx,0.02,0.18),(dx+0.45,0.02,0.18),(dx+0.45,0.02,0.02),(dx,0.02,0.02)],
               shade(0xF2D24A,r.ambient))
    for i in range(5):
        cxw=-1.5+i*0.75
        r.poly([(cxw,0.035,3.3),(cxw+0.42,0.035,3.3),(cxw+0.42,0.035,2.1),(cxw,0.035,2.1)],
               shade(0xE8ECF2,r.ambient),200)
    for lx in (-1.9,0,1.9):
        r.capsule((lx,0,1.05),(lx,1.85,1.05),0.035,shade(0x2E3444,r.ambient))
        r.capsule((lx,1.85,1.05),(lx+0.3,1.92,0.95),0.028,shade(0x2E3444,r.ambient))
        glow=r.plan.tod!="DAY"
        if glow: r.disc((lx+0.32,1.88,0.95),0.20,0xFFC46B,70)
        r.disc((lx+0.32,1.88,0.95),0.075,0xFFD98A if glow else shade(0xD8DEE8,r.ambient))
    r.capsule((1.62,0,1.25),(1.62,1.7,1.25),0.04,shade(0x2E3444,r.ambient))
    r.box((1.62,1.95,1.25),0.22,0.62,0.22,0x22262E)
    cycle=r.t%4.5
    for i,(lc,on) in enumerate([(0xE83A2A,cycle<1.8),(0xF2B02A,1.8<=cycle<=2.4),(0x3AC45E,cycle>=2.4)]):
        r.disc((1.62,2.14-i*0.19,1.38),0.062,lc if on else shade(lc,0.32))
    hx=hero_x(r.plan,r.t)
    if r.plan.variant=="walker":
        draw_car(r,1.7-3.4*r.progress,-0.45,0.72,0x3E6B8A,True)
        r.shadow((hx,0,1.55),0.45,0.32,85,0.04)
        person(r,hx,0.03,1.55,1.0,r.t*6.8,0xB03A2A,0x2E3A4E,0xC98A5E,hat=0x2E3A4E)
    else:
        person(r,1.5-3.0*r.progress,0.03,-1.15,0.72,-r.t*6.2,0x3E8A6B,0x33404F,0xE8B088)
        draw_car(r,hx,0.45,1.0,0xC43A2E,False)

def draw_animal(r,x,z,variant):
    body,belly,s={"fox":(0xD9702B,0xF6EFE0,0.78),"horse":(0x7A4A28,0x5E3820,1.12),
        "wolf":(0x6B7280,0xB8BEC8,0.92),"rabbit":(0xB8B0A4,0xF6EFE0,0.55)}.get(
        variant,(0xB07A44,0xEADFC8,0.95))
    hop=abs(math.sin(r.t*7))*0.16 if variant=="rabbit" else 0
    phase=r.t*7.2; body_y=0.78*s+hop+0.02*math.sin(phase*2); body_c=shade(body,r.ambient)
    for lx,sign,side,sf in [(0.34,1,0.09,1),(0.34,-1,-0.09,0.8),(-0.34,-1,0.09,1),(-0.34,1,-0.09,0.8)]:
        swing=math.sin(phase)*sign; foot_x=x+(lx+swing*0.20)*s
        lift=max(0.0,math.cos(phase)*sign)*0.13*s+hop
        hip=(x+lx*s,body_y-0.08*s,z+side*s)
        knee=((hip[0]+foot_x)/2+(0.05 if lx>0 else -0.05)*s,body_y*0.52+lift*0.5,z+side*s)
        foot=(foot_x,0.03+lift,z+side*s)
        r.capsule(hip,knee,0.062*s,shade(body_c,sf)); r.capsule(knee,foot,0.045*s,shade(body_c,sf))
    r.capsule((x-0.42*s,body_y,z),(x+0.42*s,body_y,z),0.21*s,body_c)
    r.capsule((x-0.30*s,body_y-0.13*s,z+0.10*s),(x+0.30*s,body_y-0.13*s,z+0.10*s),
              0.11*s,shade(belly,r.ambient))
    if variant=="deer":
        for i in range(5):
            r.disc((x-0.3*s+i*0.16*s,body_y+0.10*s-(i%2)*0.09*s,z+0.19*s),0.035*s,
                   shade(0xF6EFE0,r.ambient))
    head_bob=0.04*s*math.sin(phase*2+0.6)
    neck=(x+0.40*s,body_y+0.08*s,z); head=(x+0.66*s,body_y+0.38*s+head_bob,z)
    r.capsule(neck,head,0.115*s,body_c)
    if variant=="horse":
        r.capsule((neck[0]-0.08*s,neck[1]+0.10*s,z),(head[0]-0.10*s,head[1]+0.12*s,z),
                  0.07*s,shade(0x3A2A1E,r.ambient))
    r.disc(head,0.155*s,body_c)
    r.capsule(head,(head[0]+0.24*s,head[1]-0.06*s,z+0.03*s),0.075*s,shade(belly,r.ambient))
    r.disc((head[0]+0.26*s,head[1]-0.05*s,z+0.05*s),0.038*s,0x1A1410)
    r.disc((head[0]+0.07*s,head[1]+0.05*s,z+0.12*s),0.024*s,0x1A1410)
    if variant=="deer":
        for side in (0.07,-0.05):
            base=(head[0]-0.04*s,head[1]+0.13*s,z+side*s)
            r.capsule(base,(base[0]-0.10*s,base[1]+0.34*s,base[2]),0.022*s,shade(0x8A6A44,r.ambient))
            r.capsule((base[0]-0.05*s,base[1]+0.17*s,base[2]),
                      (base[0]+0.08*s,base[1]+0.30*s,base[2]),0.018*s,shade(0x8A6A44,r.ambient))
            r.capsule((base[0]-0.09*s,base[1]+0.28*s,base[2]),
                      (base[0]-0.22*s,base[1]+0.40*s,base[2]),0.016*s,shade(0x8A6A44,r.ambient))
        r.disc((head[0]-0.10*s,head[1]+0.12*s,z+0.08*s),0.07*s,body_c,255,0.6)
    elif variant=="rabbit":
        for side in (0.06,-0.04):
            flop=0.10*s*math.sin(r.t*7+side*10)
            r.capsule((head[0]-0.03*s,head[1]+0.12*s,z+side*s),
                      (head[0]-0.16*s+flop,head[1]+0.48*s,z+side*s),0.045*s,body_c)
    else:
        for side in (0.07,-0.05):
            r.poly([(head[0]-0.09*s,head[1]+0.10*s,z+side*s),
                    (head[0]+0.03*s,head[1]+0.10*s,z+side*s),
                    (head[0]-0.03*s,head[1]+0.30*s,z+side*s)],body_c)
    wag=0.08*s*math.sin(r.t*5); tail_len=0.42 if variant in ("fox","wolf") else 0.26
    r.capsule((x-0.48*s,body_y+0.08*s,z),(x-(0.48+tail_len)*s,body_y-0.10*s+wag,z),
              (0.10 if variant=="fox" else 0.055)*s,body_c)
    if variant in ("fox","deer","rabbit"):
        r.disc((x-(0.48+tail_len)*s,body_y-0.10*s+wag,z),0.075*s,shade(0xF6EFE0,r.ambient))

def draw_forest(r):
    top,bottom=sky_colors(r); r.sky(top,bottom)
    sun_moon_stars(r,1.5,3.25); cloud(r,-1.2,3.4,-3.0,0.8)
    for i in range(7):
        tx=-2.7+i*0.9
        if i%2==0: pine(r,tx,-2.5,1.5,i*1.3)
        else: round_tree(r,tx,-2.55,1.25,i*1.7)
    ground(r,0x3E7040)
    r.poly([(-4.2,0.02,1.35),(4.2,0.02,1.35),(4.2,0.02,0.15),(-4.2,0.02,0.15)],
           shade(0x7A9A52,r.ambient))
    pine(r,-2.15,-1.1,1.35,0.5); round_tree(r,2.2,-1.2,1.15,2.2)
    pine(r,1.55,-1.7,1.0,3.1); round_tree(r,-1.5,-1.8,0.95,1.1)
    for bx,bz,bs in [(-1.8,0.1,0.42),(1.9,0.2,0.5),(-0.9,-0.7,0.36),(1.0,-0.8,0.4)]:
        r.disc((bx,bs*0.62,bz),bs,shade(0x2E6B3E,r.ambient),255,0.72)
        r.disc((bx+bs*0.5,bs*0.5,bz+0.08),bs*0.7,shade(0x3A7D4A,r.ambient),255,0.72)
    if r.plan.tod=="DAY":
        for i in range(3):
            rx=-1.2+i*1.1+0.15*math.sin(r.t*0.5+i)
            r.poly([(rx,3.4,-1.2),(rx+0.35,3.4,-1.2),(rx+0.85,0,-0.4),(rx+0.35,0,-0.4)],0xFFF2B0,42)
    if r.plan.tod=="NIGHT":
        for i in range(22):
            fx=-2.2+(i*43%100)/100*4.4+0.12*math.sin(r.t*1.3+i*2.1)
            fy=0.35+(i*29%100)/100*1.5+0.08*math.cos(r.t*1.7+i)
            blink=0.5+0.5*math.sin(r.t*3+i*2.7)
            r.disc((fx,fy,0.4),0.028,0xFFE98A,int(60+180*blink))
    for i in range(26):
        gx=-2.6+(i*37%100)/100*5.2; gz=-0.9+(i*53%100)/100*2.4
        sway=0.04*math.sin(r.t*2+i*1.9)
        r.capsule((gx,0,gz),(gx+sway,0.20,gz),0.016,shade(0x55A85E,r.ambient))
        if i%4==0:
            r.disc((gx+sway,0.23,gz),0.038,shade([0xF2E14A,0xF28AB2,0xFFFFFF][i%3],r.ambient))
    hx=hero_x(r.plan,r.t)
    r.shadow((hx,0,0.72),0.62,0.36,85)
    draw_animal(r,hx,0.72,r.plan.variant or "deer")
    pine(r,-2.55,1.5,1.9,4); round_tree(r,2.6,1.6,1.5,5)
    bird(r,-0.8+0.3*math.sin(r.t*0.4),3.05,-1.8,0.75,0.5); bird(r,0.7,3.35,-2.1,0.6,2.8)

def palm(r,x,z,s,phase):
    lean=0.16*s; top=(x+lean,1.55*s,z)
    r.capsule((x,0,z),(x+lean*0.5,0.8*s,z),0.065*s,shade(0x8A6238,r.ambient))
    r.capsule((x+lean*0.5,0.8*s,z),top,0.055*s,shade(0x8A6238,r.ambient))
    for k in range(7):
        ang=-1.25+k*0.42; sway=0.05*math.sin(r.t*1.6+phase+k)
        mid=(top[0]+math.sin(ang)*0.55*s, top[1]+(0.30-abs(ang)*0.10)*s+sway, z)
        end=(top[0]+math.sin(ang)*0.95*s, top[1]+(-0.05-abs(ang)*0.16)*s+sway, z)
        r.capsule(top,mid,0.030*s,shade(0x3A8A4A,r.ambient))
        r.capsule(mid,end,0.022*s,shade(0x2E7D42,r.ambient))
    r.disc((top[0]+0.06*s,top[1]-0.10*s,z+0.05),0.07*s,shade(0xD98A2B,r.ambient))
    r.disc((top[0]-0.07*s,top[1]-0.12*s,z+0.05),0.06*s,shade(0xC47A24,r.ambient))

def draw_camel(r,x,z,s,blanket,phase_off):
    phase=r.t*5.6+phase_off; body_y=1.02*s+0.025*math.sin(phase*2)
    fur=shade(0xC49A62,r.ambient); fur_dark=shade(0xA87F4E,r.ambient)
    r.shadow((x,0,z),0.72*s,0.4*s,85)
    for lx,sign,side,sf in [(0.36,1,0.10,1),(0.36,-1,-0.10,0.8),(-0.36,1,0.10,1),(-0.36,-1,-0.10,0.8)]:
        swing=math.sin(phase)*sign; foot_x=x+(lx+swing*0.22)*s
        lift=max(0.0,math.cos(phase)*sign)*0.14*s
        hip=(x+lx*s,body_y-0.10*s,z+side*s)
        knee=((hip[0]+foot_x)/2+0.06*s,body_y*0.55+lift*0.5,z+side*s)
        foot=(foot_x,0.03+lift,z+side*s)
        r.capsule(hip,knee,0.068*s,shade(fur,sf)); r.capsule(knee,foot,0.048*s,shade(fur,sf))
        r.disc(foot,0.055*s,shade(fur_dark,sf),255,0.55)
    r.capsule((x-0.46*s,body_y,z),(x+0.44*s,body_y,z),0.235*s,fur)
    r.disc((x-0.02*s,body_y+0.24*s,z),0.24*s,fur,255,0.82)
    r.box((x-0.02*s,body_y+0.30*s,z),0.52*s,0.30*s,0.46*s,blanket)
    r.box((x-0.02*s,body_y+0.48*s,z),0.40*s,0.10*s,0.38*s,shade(blanket,1.25))
    for i in range(5):
        tx=x-0.22*s+i*0.11*s
        r.capsule((tx,body_y+0.16*s,z+0.24*s),
                  (tx+0.02*math.sin(r.t*5+i),body_y-0.02*s,z+0.24*s),0.016*s,shade(0xF2D24A,r.ambient))
    head_bob=0.05*s*math.sin(phase*2+0.4)
    neck_base=(x+0.42*s,body_y+0.05*s,z)
    neck_mid=(x+0.62*s,body_y+0.38*s+head_bob*0.5,z)
    head=(x+0.74*s,body_y+0.62*s+head_bob,z)
    r.capsule(neck_base,neck_mid,0.105*s,fur); r.capsule(neck_mid,head,0.085*s,fur)
    r.disc(head,0.125*s,fur)
    r.capsule(head,(head[0]+0.22*s,head[1]-0.05*s,z+0.02*s),0.062*s,fur_dark)
    r.disc((head[0]+0.05*s,head[1]+0.05*s,z+0.10*s),0.022*s,0x1A1410)
    r.disc((head[0]-0.06*s,head[1]+0.12*s,z+0.05*s),0.045*s,fur_dark,255,0.7)
    bell_swing=0.06*s*math.sin(phase)
    r.capsule(neck_mid,(neck_mid[0]+bell_swing,neck_mid[1]-0.20*s,z+0.10*s),0.014*s,shade(0x8A6A44,r.ambient))
    r.disc((neck_mid[0]+bell_swing,neck_mid[1]-0.26*s,z+0.10*s),0.05*s,shade(0xF2C44A,r.ambient))
    r.capsule((x-0.52*s,body_y+0.10*s,z),
              (x-0.62*s+0.04*math.sin(r.t*4+phase_off),body_y-0.34*s,z),0.030*s,fur_dark)
    r.disc((x-0.62*s,body_y-0.38*s,z),0.05*s,fur_dark)

def draw_desert(r):
    top,bottom=sky_colors(r); r.sky(top,bottom)
    sun_moon_stars(r,-1.55,3.1); cloud(r,1.3,3.4,-3.0,0.75)
    dune_far={"DAY":0xE8C078,"SUNSET":0xD98A52,"NIGHT":0x6B5A48}[r.plan.tod]
    def dune(z,base_y,amp,color,phase):
        pts=[]
        for i in range(11):
            x=-4.2+i*0.84; y=base_y+amp*(0.5+0.5*math.sin(i*1.15+phase))
            pts.append((x,y,z))
        pts += [(4.2,-0.1,z),(-4.2,-0.1,z)]
        r.poly(pts,shade(color,r.ambient))
    dune(-2.8,0.55,0.75,dune_far,0.4); dune(-1.7,0.28,0.55,shade(dune_far,1.08),2.2)
    ground(r,shade(dune_far,1.16))
    for i in range(14):
        sx=-2.6+(((i*37%100)/100*5.2+r.t*0.7)%5.2); sz=-0.8+(i*53%100)/100*2.2
        r.capsule((sx,0.10+0.05*math.sin(r.t*3+i),sz),(sx+0.34,0.13,sz),0.014,
                  shade(0xF6E0B0,r.ambient),130)
    r.disc((1.55,0.03,-0.55),0.58,shade(0x3E9BC4,r.ambient),255,0.30)
    r.disc((1.55,0.045,-0.55),0.42,shade(0x7FC4E8,r.ambient),255,0.30)
    palm(r,2.0,-0.85,1.0,0); palm(r,1.1,-1.05,0.82,1.8)
    for bx,bz in [(-2.1,0.5),(-1.4,-0.7),(0.9,1.3)]:
        for k in range(5):
            ang=-0.7+k*0.35
            r.capsule((bx,0,bz),(bx+0.22*math.sin(ang),0.24,bz),0.014,shade(0x8A6A44,r.ambient))
    hx=hero_x(r.plan,r.t)
    if r.plan.variant=="caravan":
        draw_camel(r,hx-1.55,-0.35,0.78,0x2E7D8A,2.2)
        draw_camel(r,hx-0.80,0.05,0.88,0xB03A2A,1.1)
        draw_camel(r,hx,0.45,0.98,0xD98A2B,0)
        guide_x=hx+0.85
    else:
        draw_camel(r,hx,0.45,1.0,0xB03A2A,0); guide_x=hx+0.85
    r.shadow((guide_x,0,0.55),0.4,0.3,80)
    person(r,guide_x,0,0.55,0.88,r.t*6.0,0xF0E6D2,0x6B4A2C,0xC98A5E,hat=0xFFFFFF,arm_reach=-0.5)
    r.capsule((guide_x-0.42,0.92,0.62),(hx+0.62,1.28,0.50),0.014,shade(0x8A6A44,r.ambient))
    for i in range(6):
        r.disc((hx-0.7-i*0.34,0.02,0.55+(i%2)*0.16),0.07,shade(dune_far,r.ambient*0.82),255,0.45)
    bird(r,0.6+0.3*math.sin(r.t*0.35),3.2,-2.2,0.7,1.5)

def draw_dove(r,x,y):
    z=0.3; flap=math.sin(r.t*9)
    white=shade(0xF8F6F0,r.ambient); shade_w=shade(0xD8DCE4,r.ambient)
    r.poly([(x-0.05,y+0.06,z-0.10),(x-0.55,y+0.42+flap*0.30,z-0.12),(x-0.28,y-0.02,z-0.10)],shade_w)
    r.poly([(x-0.34,y,z),(x-0.72,y+0.14,z),(x-0.78,y-0.10,z),(x-0.40,y-0.12,z)],shade_w)
    r.capsule((x-0.36,y,z),(x+0.30,y+0.05,z),0.155,white)
    r.disc((x+0.38,y+0.14,z),0.115,white)
    r.poly([(x+0.47,y+0.16,z+0.03),(x+0.62,y+0.11,z+0.03),(x+0.47,y+0.07,z+0.03)],
           shade(0xD98A2B,r.ambient))
    r.disc((x+0.42,y+0.18,z+0.09),0.020,0x1A1410)
    r.poly([(x+0.08,y+0.08,z+0.12),(x-0.38,y+0.58+flap*0.38,z+0.12),
            (x-0.62,y+0.30+flap*0.30,z+0.12),(x-0.22,y-0.04,z+0.12)],white)
    r.capsule((x-0.05,y-0.14,z+0.05),(x-0.16,y-0.20,z+0.05),0.018,shade(0xD98A2B,r.ambient))

def draw_plane(r,x,y):
    z=0.3; body=shade(0xE84A3A,r.ambient); cream=shade(0xF6EFE0,r.ambient)
    for i in range(5):
        r.disc((x-0.85-i*0.30,y-0.05+0.06*math.sin(r.t*6-i*1.4),z-0.1),
               0.09+i*0.035,0xFFFFFF,120-i*20,0.75)
    r.poly([(x-0.72,y+0.05,z),(x-0.95,y+0.48,z),(x-0.62,y+0.42,z),(x-0.50,y+0.08,z)],body)
    r.poly([(x-0.78,y-0.02,z),(x-1.02,y-0.22,z),(x-0.62,y-0.16,z)],shade(body,0.85))
    r.capsule((x-0.78,y,z),(x+0.72,y+0.04,z),0.19,cream)
    r.capsule((x-0.78,y-0.08,z+0.08),(x+0.66,y-0.04,z+0.08),0.09,body)
    r.poly([(x+0.02,y-0.05,z+0.10),(x-0.30,y-0.40,z+0.10),
            (x-0.02,y-0.42,z+0.10),(x+0.30,y-0.08,z+0.10)],body)
    r.disc((x+0.28,y+0.16,z+0.10),0.13,shade(0xBFE0F2,max(0.75,r.ambient)),255,0.8)
    r.disc((x+0.28,y+0.15,z+0.14),0.075,shade(0x8A5A3A,r.ambient))
    for i in range(3):
        r.disc((x-0.12-i*0.24,y+0.09,z+0.16),0.052,shade(0x3E6B8A,r.ambient))
    prop_x=x+0.88
    r.disc((prop_x,y+0.04,z+0.05),0.42,0x3A3A42,34,1.0)
    ang=r.t*28
    r.capsule((prop_x,y+0.04-0.40*math.cos(ang),z+0.06),
              (prop_x,y+0.04+0.40*math.cos(ang),z+0.06),0.035,shade(0x5E3820,r.ambient))
    r.disc((prop_x,y+0.04,z+0.08),0.07,body)

def draw_sky(r):
    top,bottom=sky_colors(r); r.sky(top,bottom)
    sun_moon_stars(r,1.6,3.5)
    cloud(r,-1.8,3.3,-2.6,1.1); cloud(r,0.9,3.7,-2.9,0.9)
    cloud(r,-0.9,2.45,-1.7,0.85); cloud(r,1.9,2.7,-1.9,0.95)
    cloud(r,-2.2,1.55,-1.1,1.0); cloud(r,2.3,1.35,-0.9,1.1)
    r.poly([(-4.2,-0.2,-2.8),(-2.6,0.75,-2.8),(-1.4,0.25,-2.8),(-0.2,0.95,-2.8),
            (1.1,0.3,-2.8),(2.4,0.8,-2.8),(4.2,0.1,-2.8),(4.2,-0.2,-2.8)],
           shade(0x4A5E78,r.ambient))
    hx=hero_x(r.plan,r.t); hy=2.05+0.16*math.sin(r.t*1.8)
    if r.plan.variant=="plane": draw_plane(r,hx,hy)
    else: draw_dove(r,hx,hy)
    bird(r,hx-0.85,hy+0.42,-1.3,0.85,0); bird(r,hx-1.25,hy+0.15,-1.5,0.7,1.6)
    bird(r,hx-0.95,hy-0.30,-1.4,0.75,3.2)
    cloud(r,-1.5,0.75,1.3,1.25); cloud(r,1.8,0.55,1.5,1.35)

def draw_castle(r):
    top,bottom=sky_colors(r); r.sky(top,bottom)
    sun_moon_stars(r,-1.7,3.3); cloud(r,1.4,3.5,-3.0,0.85)
    r.poly([(-4.2,0.3,-2.9),(-2.4,1.3,-2.9),(-0.8,0.3,-2.9)],shade(0x4E6B52,r.ambient))
    r.poly([(1.2,0.3,-2.9),(2.9,1.15,-2.9),(4.2,0.3,-2.9)],shade(0x55755A,r.ambient))
    ground(r,0x5E7D46)
    stone,stone_dark=0x9A8F7E,0x7E7462
    r.box((0,1.05,-1.7),2.9,2.1,0.7,stone)
    for i in range(9):
        r.box((-1.36+i*0.34,2.22,-1.55),0.20,0.26,0.3,stone_dark)
    for row in range(5):
        y=0.35+row*0.42
        r.capsule((-1.52,y,-1.33),(1.52,y,-1.33),0.014,shade(stone_dark,r.ambient*0.9))
    for tx in (-1.45,1.45):
        r.box((tx,1.45,-1.65),0.85,2.9,0.85,stone)
        for i in range(3):
            r.box((tx-0.28+i*0.28,3.0,-1.5),0.17,0.22,0.26,stone_dark)
        r.poly([(tx-0.55,3.08,-1.6),(tx+0.55,3.08,-1.6),(tx,3.85,-1.6)],shade(0x8A3A34,r.ambient))
        r.capsule((tx,3.8,-1.6),(tx,4.15,-1.6),0.02,shade(0x5E4630,r.ambient))
        wave=0.05*math.sin(r.t*5+tx)
        r.poly([(tx,4.15,-1.6),(tx+0.42,4.06+wave,-1.6),(tx,3.92,-1.6)],shade(0xB03A2A,r.ambient))
        win_lit=r.plan.tod!="DAY"
        r.poly([(tx-0.09,2.15,-1.21),(tx+0.09,2.15,-1.21),(tx+0.09,2.48,-1.21),
                (tx,2.60,-1.21),(tx-0.09,2.48,-1.21)],
               0xFFC46B if win_lit else shade(0x3E4A5E,r.ambient))
    r.box((0,2.55,-2.15),1.15,1.5,0.7,stone_dark)
    r.poly([(-0.68,3.28,-2.1),(0.68,3.28,-2.1),(0,3.95,-2.1)],shade(0x8A3A34,r.ambient))
    open_p=max(0.0,min(1.0,(r.progress-0.12)/0.55)); open_=open_p*open_p*(3-2*open_p)
    r.poly([(-0.52,0,-1.32),(0.52,0,-1.32),(0.52,1.25,-1.32),(0,1.62,-1.32),(-0.52,1.25,-1.32)],
           0x1E1710)
    if open_>0.05:
        r.poly([(-0.52*open_,0,-1.31),(0.52*open_,0,-1.31),(0.52*open_,1.25,-1.31),
                (0,1.62,-1.31),(-0.52*open_,1.25,-1.31)],0xFFB84A,int(70+90*open_))
    door_w=0.50*(1-open_*0.88)
    for side in (-1,1):
        hinge_x=side*0.52; edge_x=hinge_x-side*door_w
        r.poly([(hinge_x,0,-1.30),(edge_x,0,-1.30),(edge_x,1.22,-1.30),(hinge_x,1.30,-1.30)],
               shade(0x6B4A2C,r.ambient))
        for band in range(3):
            by=0.25+band*0.42
            r.capsule((hinge_x,by,-1.28),(edge_x,by,-1.28),0.025,shade(0x3A3A42,r.ambient))
    port_y=0.55+open_*0.85
    for i in range(7):
        bx=-0.45+i*0.15
        r.capsule((bx,port_y,-1.27),(bx,port_y+0.55,-1.27),0.018,shade(0x2E323C,r.ambient))
    r.capsule((-0.5,port_y+0.1,-1.27),(0.5,port_y+0.1,-1.27),0.022,shade(0x2E323C,r.ambient))
    for bx in (-0.95,0.95):
        sway=0.06*math.sin(r.t*3.4+bx*3)
        r.poly([(bx-0.16,2.05,-1.30),(bx+0.16,2.05,-1.30),(bx+0.16+sway,1.15,-1.30),
                (bx+sway,0.92,-1.30),(bx-0.16+sway,1.15,-1.30)],shade(0x2E5E8A,r.ambient))
        r.disc((bx+sway*0.5,1.62,-1.28),0.09,shade(0xF2C44A,r.ambient))
    for tx in (-0.72,0.72):
        r.capsule((tx,0.85,-1.15),(tx,1.25,-1.15),0.03,shade(0x5E3820,r.ambient))
        flick=0.85+0.15*math.sin(r.t*11+tx*7)
        r.disc((tx,1.38,-1.15),0.11*flick,0xFF9A2A,200,1.35)
        r.disc((tx,1.40,-1.14),0.055*flick,0xFFE08A,255,1.35)
    r.poly([(-0.55,0.02,3.2),(0.55,0.02,3.2),(0.52,0.02,-1.3),(-0.52,0.02,-1.3)],
           shade(0xA89A82,r.ambient))
    for i in range(6):
        pz=2.6-i*0.68
        r.capsule((-0.52,0.03,pz),(0.52,0.03,pz),0.016,shade(0x7E7462,r.ambient))
    round_tree(r,-2.35,-0.5,1.0,0.7); pine(r,2.4,-0.6,1.25,2.4)
    r.disc((-1.7,0.10,0.9),0.22,shade(0x8A8F96,r.ambient),255,0.65)
    r.disc((1.85,0.08,1.1),0.18,shade(0x7A7F86,r.ambient),255,0.65)
    hx=hero_x(r.plan,r.t)
    r.shadow((hx,0,0.85),0.44,0.32,85,0.03)
    knight=r.plan.variant=="knight"
    person(r,hx,0.02,0.85,0.94,r.t*6.2,0x8A8F96 if knight else 0x2E5E8A,
           0x4A4038,0xE8B088,hat=0xB8BEC8 if knight else 0x8A3A34,arm_reach=0.42)
    hand_x=hx+0.42*0.94
    r.capsule((hand_x,0.35,0.97),(hand_x+0.06,2.05,0.97),0.022,shade(0x8A5A33,r.ambient))
    r.poly([(hand_x+0.01,2.02,0.97),(hand_x+0.12,2.02,0.97),(hand_x+0.065,2.28,0.97)],
           shade(0xD8DEE8,r.ambient))
    if knight:
        r.poly([(hx-0.28,1.28,1.02),(hx+0.02,1.28,1.02),(hx+0.02,0.82,1.02),
                (hx-0.13,0.62,1.02),(hx-0.28,0.82,1.02)],shade(0xB03A2A,r.ambient))
        r.disc((hx-0.13,1.05,1.04),0.07,shade(0xF2C44A,r.ambient))
    bird(r,1.1+0.25*math.sin(r.t*0.5),3.45,-2.0,0.7,0.9)

DRAW={"SEA":draw_sea,"MOUNTAIN":draw_mountain,"CITY":draw_city,"FOREST":draw_forest,
      "DESERT":draw_desert,"SKY":draw_sky,"CASTLE":draw_castle}

def render(plan,t):
    r=R(plan,t); DRAW[plan.scene](r); return r.flush()

def main():
    out=sys.argv[1] if len(sys.argv)>1 else "frame-check-v20"
    os.makedirs(out,exist_ok=True)
    cases=[
        ("sea-ship-sunset",Plan("SEA","ship","SUNSET")),
        ("sea-boat-day",Plan("SEA","boat","DAY")),
        ("mountain-river-day",Plan("MOUNTAIN","river","DAY")),
        ("mountain-waterfall-sunset",Plan("MOUNTAIN","waterfall","SUNSET")),
        ("city-car-night",Plan("CITY","car","NIGHT")),
        ("city-walker-sunset",Plan("CITY","walker","SUNSET")),
        ("forest-deer-day",Plan("FOREST","deer","DAY")),
        ("forest-fox-night",Plan("FOREST","fox","NIGHT")),
        ("desert-caravan-sunset",Plan("DESERT","caravan","SUNSET")),
        ("desert-camel-day",Plan("DESERT","camel","DAY")),
        ("sky-dove-day",Plan("SKY","dove","DAY")),
        ("sky-plane-sunset",Plan("SKY","plane","SUNSET")),
        ("castle-guard-sunset",Plan("CASTLE","guard","SUNSET")),
        ("castle-knight-night",Plan("CASTLE","knight","NIGHT")),
        ("sea-close",Plan("SEA","ship","DAY","CLOSE")),
        ("city-wide",Plan("CITY","car","DAY","WIDE")),
    ]
    frames=[]
    for name,plan in cases:
        for frac in (0.18,0.5,0.85):
            img=render(plan,plan.dur*frac)
            img.save(os.path.join(out,f"{name}-{int(frac*100)}.png"))
            if frac==0.5: frames.append((name,img))
        print(name,"ok")
    sheet=Image.new("RGB",(W*4,H*4),(20,20,20))
    for i,(name,img) in enumerate(frames):
        sheet.paste(img,((i%4)*W,(i//4)*H))
    sheet.save(os.path.join(out,"contact-sheet.png"))
    print("sheet",sheet.size)

if __name__=="__main__":
    main()
