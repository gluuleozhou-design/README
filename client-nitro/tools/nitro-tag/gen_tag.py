"""Generates the Wraith Nitro tag (v3) from one geometry: the SVG markup used by the launcher and the
standalone overlay, and the float arrays the client's NitroBadge.java draws. SVG units; the client
uses the same shapes at 1/4 scale."""
import math, json, re

HW, HH, POINT, CORNER = 130.0, 25.0, 12.0, 5.0
SKEW = math.tan(math.radians(18))
CAP = 18.0

# ---------------------------------------------------------------- letters: convex pieces, cap 18, y down
T = 6.6
LETTERS = {
    'N': (30.0, [[(0,0),(T,0),(T,CAP),(0,CAP)], [(30-T,0),(30,0),(30,CAP),(30-T,CAP)], [(0,0),(T+1.2,0),(30,CAP),(30-T-1.2,CAP)]]),
    'I': (6.8, [[(0,0),(6.8,0),(6.8,CAP),(0,CAP)]]),
    'T': (28.0, [[(0,0),(28,0),(28,5.6),(0,5.6)], [(10.6,0),(17.4,0),(17.4,CAP),(10.6,CAP)]]),
    'R': (29.0, [[(0,0),(T,0),(T,CAP),(0,CAP)], [(0,0),(22.4,0),(22.4,5.4),(0,5.4)],
                 [(21.6,0),(25.6,0),(28.4,2.8),(28.4,9.8),(25.6,12.6),(21.6,12.6)],
                 [(0,8.2),(22.4,8.2),(22.4,12.6),(0,12.6)], [(16.4,12.6),(23.2,12.6),(29,CAP),(22.2,CAP)]]),
    'O': (31.0, [[(3.6,0),(27.4,0),(31,3.6),(31,5.8),(0,5.8),(0,3.6)], [(0,12.2),(31,12.2),(31,14.4),(27.4,CAP),(3.6,CAP),(0,14.4)],
                 [(0,5.8),(6.8,5.8),(6.8,12.2),(0,12.2)], [(24.2,5.8),(31,5.8),(31,12.2),(24.2,12.2)]]),
}
GAP = 5.4
total = sum(LETTERS[c][0] for c in 'NITRO') + GAP * 4
TEXT_CX = 24.0
x = TEXT_CX - total / 2
letter_polys = []
for ch in 'NITRO':
    w, polys = LETTERS[ch]
    for poly in polys:
        pts = []
        for (px, py) in poly:
            ax, ay = x + px, py - CAP / 2          # badge space, y centred on 0
            ax -= ay * SKEW                         # lean forward (top to the right)
            pts.append((round(ax, 2), round(ay, 2)))
        letter_polys.append(pts)
    x += w + GAP

# ---------------------------------------------------------------- the flame: cubic outlines in a 1 x 1.3 box, y down
def flame_paths(tip=(0.70, 0.00), lick=(0.24, 0.30), bulge=(0.86, 0.52), heart=(0.46, 0.70)):
    tx, ty = tip; lx, ly = lick; bx, by = bulge; hx, hy = heart
    outer = (f"M0.50,1.30 C0.18,1.30 0.00,1.08 0.02,0.82 C0.04,0.58 0.20,0.46 {lx},{ly} "
             f"C0.30,0.46 0.32,0.56 0.42,0.60 C0.40,0.38 0.52,0.16 {tx},{ty} "
             f"C{tx-0.04},0.22 0.76,0.36 {bx},{by} C0.96,0.68 1.00,0.84 0.98,0.96 C0.96,1.16 0.78,1.30 0.50,1.30 Z")
    inner = (f"M0.52,1.24 C0.36,1.24 0.28,1.12 0.30,1.00 C0.32,0.88 0.42,0.82 {hx},{hy} "
             f"C0.52,0.80 0.60,0.86 0.66,0.94 C0.74,1.04 0.72,1.24 0.52,1.24 Z")
    return outer, inner

FLAMES = [flame_paths(), flame_paths((0.60, 0.05), (0.18, 0.36), (0.91, 0.49), (0.43, 0.74)),
          flame_paths((0.78, -0.03), (0.28, 0.25), (0.83, 0.56), (0.49, 0.66)), flame_paths((0.66, 0.02), (0.22, 0.31), (0.88, 0.52), (0.45, 0.71)),
          flame_paths((0.74, 0.01), (0.25, 0.29), (0.85, 0.54), (0.47, 0.69)), flame_paths()]

def sample(d, per=10):
    nums = [float(v) for v in re.findall(r'-?\d*\.?\d+', d)]
    pts = []
    cur = (nums[0], nums[1]); i = 2
    while i + 5 < len(nums):
        c1 = (nums[i], nums[i+1]); c2 = (nums[i+2], nums[i+3]); p = (nums[i+4], nums[i+5]); i += 6
        for k in range(per):
            t = k / per
            mt = 1 - t
            pts.append((mt**3*cur[0] + 3*mt*mt*t*c1[0] + 3*mt*t*t*c2[0] + t**3*p[0],
                        mt**3*cur[1] + 3*mt*mt*t*c1[1] + 3*mt*t*t*c2[1] + t**3*p[1]))
        cur = p
    return pts

def java_flame(pts):  # the client's format: x centred, height 1, y up
    return [(round((px - 0.5) / 1.3, 4), round((1.3 - py) / 1.3, 4)) for px, py in pts]

# ---------------------------------------------------------------- side flames
TONGUES = [(96, -40, 5.0, 16), (70, 32, 4.2, -14), (118, -12, 3.2, 10), (56, 14, 3.0, -8)]

def tongue_pts(side, L, curl, width, hook, n=22):
    top, bot, mid = [], [], []
    for i in range(n + 1):
        u = i / n
        px = side * (HW + L * u)
        py = curl * u * u + hook * math.sin(math.pi * u) * u * u
        half = width * 1.25 * (1 - u) ** 1.05 + 0.25
        top.append((px, py - half)); bot.append((px, py + half)); mid.append((px, py))
    return top + bot[::-1], mid

def pts_str(p): return ' '.join(f'{a:.2f},{b:.2f}' for a, b in p)

# ---------------------------------------------------------------- rounded hexagon
HEX = [(-HW, 0), (-HW + POINT, -HH), (HW - POINT, -HH), (HW, 0), (HW - POINT, HH), (-HW + POINT, HH)]
def rounded(poly, r):
    n = len(poly); out = []
    for i in range(n):
        p0, p1, p2 = poly[i - 1], poly[i], poly[(i + 1) % n]
        def toward(a, b, d):
            L = math.hypot(b[0]-a[0], b[1]-a[1]); return (a[0] + (b[0]-a[0]) * d / L, a[1] + (b[1]-a[1]) * d / L)
        a = toward(p1, p0, r); b = toward(p1, p2, r)
        out.append(('L' if out else 'M') + f'{a[0]:.2f},{a[1]:.2f} Q{p1[0]:.2f},{p1[1]:.2f} {b[0]:.2f},{b[1]:.2f}')
    return ' '.join(out) + ' Z'
HEX_D = rounded(HEX, CORNER)

# ---------------------------------------------------------------- tiles (diagonal sweep)
TILE, TGAP = 4.4, 1.8
pitch = TILE + TGAP
cols, rows = int((HW * 2 - 4) / pitch), int((HH * 2 - 5) / pitch)
x0, y0 = -cols * pitch / 2 + TGAP / 2, -rows * pitch / 2 + TGAP / 2
def inside(px, py, m=2.4):
    return abs(py) <= HH - m and abs(px) <= HW - POINT * (abs(py) / HH) - m
SWEEP_STEP_C, SWEEP_STEP_R, SWEEP_PERIOD = 24, 46, 3400   # ms per column, per row (the diagonal), cycle
tiles = []
for c in range(cols):
    for r in range(rows):
        tx, ty = x0 + c * pitch, y0 + r * pitch
        if all(inside(a, b) for a, b in [(tx, ty), (tx + TILE, ty), (tx, ty + TILE), (tx + TILE, ty + TILE)]):
            jitter = 0.80 + 0.20 * math.sin(r * 1.7 + c * 0.9)
            tiles.append((tx, ty, c * SWEEP_STEP_C + r * SWEEP_STEP_R, jitter))

# ---------------------------------------------------------------- the side fire's numbers (shared with the client)
import random as _random
FIRE_SCALE = 0.82   # a little smaller than v4
LEFT_LAG = 0.37     # the left side runs this far behind the right (s): same reach, not in lockstep
def fire_tongue(L, h, curl):
    # a flame pointing +x from (0,0): wide at the root, licking to a tip that curls
    return (f"M0,{-h:.2f} C{L*0.22:.2f},{-h*1.25:.2f} {L*0.5:.2f},{-h*0.7+curl*0.4:.2f} {L*0.72:.2f},{curl*0.7-h*0.2:.2f} "
            f"C{L*0.85:.2f},{curl*0.9-h*0.08:.2f} {L*0.95:.2f},{curl:.2f} {L:.2f},{curl:.2f} "
            f"C{L*0.9:.2f},{curl+h*0.1:.2f} {L*0.8:.2f},{curl*0.8+h*0.2:.2f} {L*0.62:.2f},{curl*0.55+h*0.45:.2f} "
            f"C{L*0.42:.2f},{curl*0.3+h*0.95:.2f} {L*0.2:.2f},{h*1.2:.2f} 0,{h:.2f} Z")
_LAYERS = [  # class, length, half-width at the root, curl, angle, flicker period, layer index
    ('nt-fire-glow', 150, 22, 0, 0, 1.3, 0), ('nt-fire-deep', 128, 15, -10, -10, 0.9, 1), ('nt-fire-deep', 112, 13, 12, 12, 1.05, 1),
    ('nt-fire-mid', 118, 11, -6, -4, 0.7, 2), ('nt-fire-mid', 92, 10, 14, 16, 0.82, 2), ('nt-fire-mid', 84, 9, -16, -20, 0.95, 2),
    ('nt-fire-mid', 70, 8, 8, 26, 0.62, 2), ('nt-fire-hot', 58, 6, -3, 2, 0.5, 3), ('nt-fire-core', 26, 3.4, 0, 0, 0.42, 4)]
_rnd = _random.Random(7)
FIRE = []
for cls, L, h, curl, ang, per, layer in _LAYERS:
    k1, k2, k3 = _rnd.uniform(1.1, 1.35), _rnd.uniform(0.75, 0.9), _rnd.uniform(0.95, 1.2)
    w1, w2 = _rnd.uniform(0.8, 0.95), _rnd.uniform(1.05, 1.25)
    FIRE.append(dict(cls=cls, L=L * FIRE_SCALE, h=h * FIRE_SCALE, curl=curl * FIRE_SCALE, ang=ang, per=per, layer=layer,
                     k=[1, round(k1, 3), round(k2, 3), round(k3, 3), 1], w=[1, round(w1, 3), round(w2, 3), 1, 1]))
EMBERS = []  # reach, start y, control y, drift, duration, phase, radius
for e in range(12):
    L = _rnd.uniform(70, 170) * FIRE_SCALE; drift = _rnd.uniform(-38, 38) * FIRE_SCALE; dur = _rnd.uniform(0.9, 1.9)
    ph = _rnd.uniform(0, dur); y0 = _rnd.uniform(-6, 6) * FIRE_SCALE
    cy = y0 + drift * 0.2 + _rnd.uniform(-8, 8) * FIRE_SCALE
    rr = _rnd.uniform(1.2, 2.6)
    EMBERS.append((round(L, 2), round(y0, 2), round(cy, 2), round(drift, 2), round(dur, 2), round(ph, 2), round(rr, 2)))

# ---------------------------------------------------------------- the SVG
FX, FY, FH = -83.0, 0.0, 37.0
fs = FH / 1.3
def svg():
    o = []
    A = o.append
    A('<svg class="nitro-tag" viewBox="-270 -70 540 140" xmlns="http://www.w3.org/2000/svg" aria-label="Nitro">')
    A('<defs>')
    A('<linearGradient id="IDf" x1="0" y1="0" x2="0" y2="1"><stop offset="0" class="nt-fill-top"/><stop offset="1" class="nt-fill-bot"/></linearGradient>')
    A('<linearGradient id="IDw" x1="0" y1="0" x2="0" y2="1"><stop offset="0" class="nt-word-top"/><stop offset="1" class="nt-word-bot"/></linearGradient>')
    for side, tag in ((1, 'r'), (-1, 'l')):
        A(f'<linearGradient id="ID{tag}" gradientUnits="userSpaceOnUse" x1="{side*HW}" y1="0" x2="{side*(HW+120)}" y2="0">'
          '<stop offset="0" class="nt-tongue-0"/><stop offset=".3" class="nt-tongue-1"/><stop offset="1" class="nt-tongue-2"/></linearGradient>')
    # the edge: a gradient turning slowly round the tag
    A('<linearGradient id="IDe" gradientUnits="userSpaceOnUse" x1="-140" y1="0" x2="140" y2="0">'
      '<stop offset="0" class="nt-e-a"/><stop offset=".3" class="nt-e-b"/><stop offset=".5" class="nt-e-c"/><stop offset=".72" class="nt-e-b"/><stop offset="1" class="nt-e-a"/>'
      '<animateTransform attributeName="gradientTransform" type="rotate" from="0 0 0" to="360 0 0" dur="11s" repeatCount="indefinite"/></linearGradient>')
    A('<linearGradient id="IDfg" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="150" y2="0">'
      '<stop offset="0" class="nt-fg-0"/><stop offset=".14" class="nt-fg-1"/><stop offset=".42" class="nt-fg-2"/><stop offset=".72" class="nt-fg-3"/><stop offset="1" class="nt-fg-4"/></linearGradient>')
    A('<filter id="IDfire" x="-20%" y="-120%" width="140%" height="340%" color-interpolation-filters="sRGB">'
      '<feTurbulence type="fractalNoise" baseFrequency="0.045 0.11" numOctaves="2" seed="9" result="n">'
      '<animate attributeName="baseFrequency" values="0.045 0.11;0.055 0.085;0.038 0.13;0.05 0.1;0.045 0.11" dur="1.6s" repeatCount="indefinite"/></feTurbulence>'
      '<feDisplacementMap in="SourceGraphic" in2="n" scale="15" xChannelSelector="R" yChannelSelector="G" result="d"/>'
      '<feGaussianBlur in="d" stdDeviation="5" result="bloom"/><feGaussianBlur in="d" stdDeviation=".9" result="soft"/>'
      '<feMerge><feMergeNode in="bloom"/><feMergeNode in="soft"/></feMerge></filter>')
    A('<radialGradient id="IDfl" cx=".5" cy=".78" r=".8"><stop offset="0" class="nt-flame-0"/><stop offset=".55" class="nt-flame-m"/><stop offset="1" class="nt-flame-1"/></radialGradient>')
    A('<filter id="IDb" x="-50%" y="-90%" width="200%" height="280%"><feGaussianBlur stdDeviation="7"/></filter>')
    A('<filter id="IDs" x="-50%" y="-90%" width="200%" height="280%"><feGaussianBlur stdDeviation="2.4"/></filter>')
    A('<filter id="IDp" x="-200%" y="-200%" width="500%" height="500%"><feGaussianBlur stdDeviation="1.6"/></filter>')
    A(f'<path id="IDhex" d="{HEX_D}"/>')
    A('<clipPath id="IDc"><use href="#IDhex"/></clipPath>')
    A('</defs>')
    A('<g class="nt-root">')
    # side flames: raging fire. Layered tongues (a wide deep glow, the main flames, a hot core)
    # flicker in length and width, the whole fire churned by animated turbulence, embers spitting
    # out. Both sides share one set of numbers (FIRE, EMBERS below; the client draws the same), the
    # left only a little behind in time, so neither reaches further than the other.
    for side, tag in ((1, 'r'), (-1, 'l')):
        lag = 0.0 if side > 0 else LEFT_LAG
        A(f'<g class="nt-wing {"nt-right" if side > 0 else "nt-left"}">')
        A(f'<g transform="translate({side*(HW-2):.1f} 0) scale({side} 1)">')
        A('<g filter="url(#IDfire)">')
        for f in FIRE:
            L, h, curl, ang, per = f['L'], f['h'], f['curl'], f['ang'], f['per']
            k, w = f['k'], f['w']
            sc = ';'.join(f'{k[i]:.3f} {w[i]:.3f}' for i in range(5))
            A(f'<g transform="rotate({ang})"><g>'
              f'<animateTransform attributeName="transform" type="scale" values="{sc}" dur="{per:.2f}s" begin="{-lag:.2f}s" repeatCount="indefinite" calcMode="spline" keySplines=".4 0 .6 1;.4 0 .6 1;.4 0 .6 1;.4 0 .6 1"/>'
              f'<path class="nt-fire {f["cls"]}" d="{fire_tongue(L, h, curl)}" fill="url(#IDfg)">'
              f'<animate attributeName="d" values="{fire_tongue(L, h, curl)};{fire_tongue(L*0.96, h*1.06, curl - 9*FIRE_SCALE)};{fire_tongue(L*1.03, h*0.94, curl + 8*FIRE_SCALE)};{fire_tongue(L, h, curl)}" dur="{per*2.3:.2f}s" begin="{-lag:.2f}s" repeatCount="indefinite"/></path>'
              f'</g></g>')
        A('</g>')
        for e in EMBERS:
            L, y0, cy, drift, dur, ph, rr = e
            beg = -(ph + lag)
            path = f"M0,{y0:.2f} Q{L*0.5:.2f},{cy:.2f} {L:.2f},{y0 + drift:.2f}"
            A(f'<circle class="nt-ember" r="{rr:.2f}" filter="url(#IDp)">'
              f'<animateMotion path="{path}" dur="{dur:.2f}s" begin="{beg:.2f}s" repeatCount="indefinite" calcMode="spline" keyPoints="0;1" keyTimes="0;1" keySplines=".15 .5 .45 1"/>'
              f'<animate attributeName="opacity" values="0;1;.4;.9;0" keyTimes="0;.1;.4;.6;1" dur="{dur:.2f}s" begin="{beg:.2f}s" repeatCount="indefinite"/>'
              f'<animate attributeName="r" values="{rr:.2f};{rr*0.3:.2f}" dur="{dur:.2f}s" begin="{beg:.2f}s" repeatCount="indefinite"/></circle>')
        A('</g>')
        A(f'<circle cx="{side*HW}" cy="0" r="9" class="nt-point" filter="url(#IDs)"/>')
        A('</g>')
    # the body
    A('<g class="nt-body">')
    A('<use href="#IDhex" class="nt-halo" filter="url(#IDb)"/>')
    A('<use href="#IDhex" fill="url(#IDf)" class="nt-glass"/>')
    A('<g clip-path="url(#IDc)">')
    A('<polygon points="-48,-30 -20,-30 -60,30 -88,30" class="nt-sheen"/><polygon points="6,-30 16,-30 -24,30 -34,30" class="nt-sheen nt-sheen2"/>')
    A('<polygon points="40,-30 54,-30 14,30 0,30" class="nt-sheen nt-sheen2"/>')
    A('<g class="nt-leds">')
    for tx, ty, delay, j in tiles:
        A(f'<rect class="nt-led" x="{tx:.2f}" y="{ty:.2f}" width="{TILE}" height="{TILE}" rx=".9" fill-opacity="{j:.2f}" style="animation-delay:{delay}ms"/>')
    A('</g>')
    A('</g>')
    A('<use href="#IDhex" class="nt-edge-glow" filter="url(#IDs)"/>')
    A(f'<path d="{HEX_D}" class="nt-edge" stroke="url(#IDe)" pathLength="100"/>')
    A('<circle r="3" class="nt-glint" filter="url(#IDs)"><animateMotion dur="6s" repeatCount="indefinite" rotate="auto"><mpath href="#IDhex"/></animateMotion></circle>')
    A('</g>')
    # the flame: its outlines scaled into the tag's own units here (no tiny scaled group with
    # filters inside it: WebKit drops those, which hid the flame in some viewers)
    ox, oy = FX - 0.5 * fs, FY - FH / 2
    def place(d):
        toks = re.findall(r'[A-Za-z]|-?\d*\.?\d+', d)
        out, coord = [], 0
        for t in toks:
            if re.match(r'[A-Za-z]', t):
                out.append(t); coord = 0
            else:
                v = float(t)
                out.append(f'{(ox + v * fs) if coord % 2 == 0 else (oy + v * fs):.2f}'); coord += 1
        return ' '.join(out)
    A('<g class="nt-flame">')
    A(f'<ellipse cx="{ox + 0.5 * fs:.2f}" cy="{oy + 0.82 * fs:.2f}" rx="{0.62 * fs:.2f}" ry="{0.62 * fs:.2f}" class="nt-flame-glow" filter="url(#IDs)">'
      f'<animate attributeName="rx" values="{0.55*fs:.2f};{0.72*fs:.2f};{0.58*fs:.2f};{0.66*fs:.2f};{0.55*fs:.2f}" dur="1.3s" repeatCount="indefinite"/>'
      f'<animate attributeName="ry" values="{0.6*fs:.2f};{0.78*fs:.2f};{0.62*fs:.2f};{0.7*fs:.2f};{0.6*fs:.2f}" dur="1.3s" repeatCount="indefinite"/></ellipse>')
    A('<g class="nt-flare">')
    outs = ';'.join(place(f[0]) for f in FLAMES); ins = ';'.join(place(f[1]) for f in FLAMES)
    spl = ';'.join(['.45 0 .55 1'] * (len(FLAMES) - 1))
    A(f'<path class="nt-outer" d="{place(FLAMES[0][0])}" fill="url(#IDfl)"><animate attributeName="d" values="{outs}" dur="1.7s" repeatCount="indefinite" calcMode="spline" keySplines="{spl}"/></path>')
    A(f'<path class="nt-inner" d="{place(FLAMES[0][1])}"><animate attributeName="d" values="{ins}" dur="1.3s" repeatCount="indefinite" calcMode="spline" keySplines="{spl}"/></path>')
    A('</g>')
    for k in range(6):
        sx = 0.38 + k * 0.06
        sp = place(f"M{sx:.2f},.25 C{sx-0.12:.2f},-.05 {sx+0.14:.2f},-.3 {sx+0.02:.2f},-.62")
        A(f'<circle class="nt-spark" r="{0.03 * fs:.2f}" filter="url(#IDp)">'
          f'<animateMotion path="{sp}" dur="{1.1 + k * 0.23:.2f}s" begin="-{k * 0.37:.2f}s" repeatCount="indefinite"/>'
          f'<animate attributeName="opacity" values="0;1;.8;0" keyTimes="0;.15;.6;1" dur="{1.1 + k * 0.23:.2f}s" begin="-{k * 0.37:.2f}s" repeatCount="indefinite"/></circle>')
    A('</g>')
    # the lettering: heavy, wide, leaning
    letters = ''.join(f'<polygon points="{pts_str(p)}"/>' for p in letter_polys)
    A('<g class="nt-text">')
    A(f'<g class="nt-word-glow" filter="url(#IDs)">{letters}</g>')
    A(f'<g class="nt-word-depth" transform="translate(1.4 1.8)">{letters}</g>')
    A(f'<g class="nt-word" fill="url(#IDw)">{letters}</g>')
    A('</g>')
    A('</g></svg>')
    s = '\n'.join(o)
    # the flame's own blur
    return s

markup = svg()
open('/home/claude/nitro-tag/tag.svg.txt', 'w').write(markup)

# ---------------------------------------------------------------- Java arrays (client units = SVG / 4)
def jf(v): return f'{v:.3f}f'
java = []
java.append('    // ---- generated by nitro-tag/gen_tag.py (v3): shapes shared with the launcher and the overlay ----')
java.append(f'    public static final float HW = {HW/4}f, HH = {HH/4}f, POINT = {POINT/4}f;')
java.append('    /** NITRO, as convex pieces (x, y pairs), already leaning, centred on the tag. */')
java.append('    private static final float[][] LETTERS = {')
for p in letter_polys:
    java.append('            {' + ', '.join(f'{jf(a/4)}, {jf(b/4)}' for a, b in p) + '},')
java.append('    };')
for name, idx in (('OUTER', 0), ('INNER', 1)):
    pts = java_flame(sample(FLAMES[0][idx], 8 if idx == 0 else 6))
    java.append(f'    private static final float[][] {name} = {{')
    line = '            '
    for a, b in pts:
        line += f'{{{a}f, {b}f}}, '
        if len(line) > 110:
            java.append(line.rstrip()); line = '            '
    if line.strip(): java.append(line.rstrip())
    java.append('    };')
java.append('    /** The side fire (client units = SVG / 4): length, half-width, curl, angle, period, layer, then scale keyframes k1..k3, w1, w2. */')
java.append('    private static final float[][] FIRE = {')
for f in FIRE:
    java.append('            {' + ', '.join(jf(v) for v in [f['L']/4, f['h']/4, f['curl']/4, f['ang'], f['per'], f['layer'], f['k'][1], f['k'][2], f['k'][3], f['w'][1], f['w'][2]]) + '},')
java.append('    };')
java.append('    /** Embers (client units): reach, start y, control y, drift, duration, phase, radius. */')
java.append('    private static final float[][] EMBERS = {')
for e in EMBERS:
    java.append('            {' + ', '.join(jf(v) for v in [e[0]/4, e[1]/4, e[2]/4, e[3]/4, e[4], e[5], e[6]/4]) + '},')
java.append('    };')
java.append(f'    private static final float FIRE_CURL_A = {jf(-9*FIRE_SCALE/4)}, FIRE_CURL_B = {jf(8*FIRE_SCALE/4)}, LEFT_LAG = {jf(LEFT_LAG)};')
open('/home/claude/nitro-tag/java_arrays.txt', 'w').write('\n'.join(java))
print('svg', len(markup), 'tiles', len(tiles), 'cols', cols, 'rows', rows, 'letters', len(letter_polys), 'text width', total)
