"""Wraith 1.7 showcase: a music video cut to song.py, composited from real client and launcher footage.

usage: python3 showcase.py out.mp4 [from_s to_s] [--stills t1,t2,...]
Footage: /tmp/sv (client, rendered by the preview harness on black) and /tmp/rec (launcher recordings).
"""
import os
import sys
import math
import subprocess
import functools
import numpy as np
import cv2
from PIL import Image, ImageDraw, ImageFont

W, H, FPS = 1920, 1080, 30
BPM = 128.0
BEAT = 60.0 / BPM
BAR = BEAT * 4
SV, REC = '/tmp/sv/', '/tmp/rec/'
FONTS = '/home/claude/wraith/src/main/resources/assets/wraith/font/'
GF = '/usr/share/fonts/truetype/google-fonts/'


def bar(b, beat=0.0):
    return (b * 4 + beat) * BEAT


# ------------------------------------------------------------------ easing

def clamp(x, a=0.0, b=1.0):
    return max(a, min(b, x))


def sm(x):
    x = clamp(x)
    return x * x * (3 - 2 * x)


def ease_out(x, p=3):
    x = clamp(x)
    return 1 - (1 - x) ** p


def ease_io(x):
    x = clamp(x)
    return 4 * x ** 3 if x < 0.5 else 1 - (-2 * x + 2) ** 3 / 2


def ease_expo(x):
    x = clamp(x)
    return 1.0 if x >= 1 else 1 - 2 ** (-10 * x)


def back(x, s=1.7):
    x = clamp(x) - 1
    return 1 + (s + 1) * x ** 3 + s * x ** 2


def lerp(a, b, t):
    return a + (b - a) * t


def hexrgb(h):
    h = h.lstrip('#')
    return np.array([int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)], np.float32)


THEME = {  # accent colours, for tints and glows
    'Void': hexrgb('a78bfa'), 'Wraith': hexrgb('8fb4ff'), 'Ice': hexrgb('9fdcff'), 'Ghost': hexrgb('d8dde8'),
    'Emerald': hexrgb('34d399'), 'Blood Moon': hexrgb('ff4d5e'), 'Monochrome': hexrgb('e5e5e5'),
    'Gilded Obsidian': hexrgb('e0b84a'),
}

# ------------------------------------------------------------------ footage

class Src:
    """Sequential frames from a clip, opened at `start` (seconds). at(t) never goes backwards."""

    def __init__(self, path, start=0.0):
        self.path, self.start = path, max(0.0, start)
        w, h = map(int, subprocess.check_output(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries',
                                                  'stream=width,height', '-of', 'csv=p=0', path]).decode().strip().split(','))
        self.w, self.h = w, h
        self.p = subprocess.Popen(['ffmpeg', '-v', 'error', '-ss', f'{self.start:.4f}', '-i', path, '-f', 'rawvideo',
                                   '-pix_fmt', 'rgb24', '-'], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, bufsize=w * h * 3 * 2)
        self.idx, self.cur = -1, np.zeros((h, w, 3), np.float32)

    def at(self, t):
        want = int(round((t - self.start) * FPS))
        while self.idx < want:
            buf = self.p.stdout.read(self.w * self.h * 3)
            if len(buf) < self.w * self.h * 3:
                self.idx = want
                break
            self.idx += 1
            if self.idx >= want:
                self.cur = np.frombuffer(buf, np.uint8).reshape(self.h, self.w, 3).astype(np.float32) / 255.0
        return self.cur

    def close(self):
        try:
            self.p.stdout.close()
            self.p.kill()
        except Exception:
            pass


OPEN = {}


def src(key, path, start):
    """One open reader per (shot key); opened at the shot's in-point."""
    if key not in OPEN:
        OPEN[key] = Src(path, start)
    return OPEN[key]


def close_all(except_keys=()):
    for k in list(OPEN):
        if k not in except_keys:
            OPEN[k].close()
            del OPEN[k]


# ------------------------------------------------------------------ background

_yy, _xx = np.mgrid[0:270, 0:480].astype(np.float32)
RNG = np.random.default_rng(7)
PARTS = RNG.random((140, 4)).astype(np.float32)  # x, y, speed, size


def background(T, tint, energy=1.0):
    """A dark stage: a tinted radial falloff, two drifting light pools, slow motes."""
    c = np.asarray(tint, np.float32)
    small = np.zeros((270, 480, 3), np.float32)
    r = np.sqrt((_xx - 240) ** 2 + ((_yy - 150) * 1.3) ** 2) / 280
    small += (0.055 * np.exp(-r * r * 2.2))[..., None] * c[None, None] * energy
    for k, (ax, ay, sp, rad, amt) in enumerate(((0.3, 0.35, 0.11, 120, 0.09), (0.72, 0.62, 0.08, 150, 0.07))):
        px = 480 * (ax + 0.18 * math.sin(T * sp * 2 + k * 2))
        py = 270 * (ay + 0.14 * math.cos(T * sp * 1.7 + k))
        d = ((_xx - px) ** 2 + (_yy - py) ** 2) / (rad * rad)
        small += (amt * np.exp(-d))[..., None] * (c * 0.8 + 0.2)[None, None] * energy
    img = cv2.resize(small, (W, H), interpolation=cv2.INTER_LINEAR)
    # motes
    layer = np.zeros((270, 480), np.float32)
    for x, y, s, z in PARTS:
        px = (x * 480 + T * 6 * (0.3 + s)) % 480
        py = (y * 270 - T * 9 * (0.2 + s)) % 270
        tw = 0.5 + 0.5 * math.sin(T * (1 + 3 * s) + x * 20)
        cv2.circle(layer, (int(px), int(py)), 1 if z < 0.8 else 2, 0.35 * tw * energy, -1, cv2.LINE_AA)
    layer = cv2.GaussianBlur(layer, (0, 0), 0.8)
    img += cv2.resize(layer, (W, H))[..., None] * (c * 0.6 + 0.4)[None, None]
    return img


# ------------------------------------------------------------------ compositing

def screen(base, layer, a=1.0):
    return 1 - (1 - base) * (1 - np.clip(layer, 0, 1) * a)


def lighten(base, layer, a=1.0):
    return np.maximum(base, layer * a) if a >= 1 else base + np.maximum(0, layer - base) * a


@functools.lru_cache(maxsize=16)
def round_mask(w, h, r, feather=2.0):
    m = np.zeros((h, w), np.uint8)
    cv2.rectangle(m, (r, 0), (w - r - 1, h - 1), 255, -1)
    cv2.rectangle(m, (0, r), (w - 1, h - r - 1), 255, -1)
    for cx, cy in ((r, r), (w - r - 1, r), (r, h - r - 1), (w - r - 1, h - r - 1)):
        cv2.circle(m, (cx, cy), r, 255, -1, cv2.LINE_AA)
    m = m.astype(np.float32) / 255
    if feather > 0:
        m = cv2.GaussianBlur(m, (0, 0), feather)
    return m


F_CAM = 1500.0


def rot(rx, ry, rz):
    a, b, c = map(math.radians, (rx, ry, rz))
    Rx = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    Ry = np.array([[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]])
    Rz = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
    return Rz @ Ry @ Rx


def project(cw, ch, cam):
    """Corners of a cw x ch card (centred) under cam = dict(rx, ry, rz, x, y, z, s)."""
    s = cam.get('s', 1.0)
    pts = np.array([[-cw / 2, -ch / 2, 0], [cw / 2, -ch / 2, 0], [cw / 2, ch / 2, 0], [-cw / 2, ch / 2, 0]]) * s
    R = rot(cam.get('rx', 0), cam.get('ry', 0), cam.get('rz', 0))
    P = pts @ R.T + np.array([cam.get('x', 0), cam.get('y', 0), F_CAM * cam.get('z', 1.0)])
    return np.stack([F_CAM * P[:, 0] / P[:, 2] + W / 2, F_CAM * P[:, 1] / P[:, 2] + H / 2], 1).astype(np.float32)


def card(canvas, img, crop, cam, radius=30, glow=None, shadow=0.75, reflect=0.0, alpha=1.0):
    """Places the crop of img as a card in 3D (cam), with a soft shadow and a coloured edge glow."""
    x0, y0, x1, y1 = crop
    piece = img[y0:y1, x0:x1]
    ch, cw = piece.shape[:2]
    target_w = cam.get('w', 1280)
    k = target_w / cw
    dst = project(cw * k, ch * k, cam)
    srcq = np.array([[0, 0], [cw, 0], [cw, ch], [0, ch]], np.float32)
    M = cv2.getPerspectiveTransform(srcq, dst)
    mask = round_mask(cw, ch, radius, 1.5)
    warped = cv2.warpPerspective(piece, M, (W, H), flags=cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT)
    wm = cv2.warpPerspective(mask, M, (W, H), flags=cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT)
    if reflect > 0:  # a faint mirror on the floor below
        fl = np.array([[0, 2], [0, 0], [0, 0], [0, 0]], np.float32)
        d2 = dst.copy()
        hgt = dst[3, 1] - dst[0, 1]
        d2 = np.array([dst[3], dst[2], dst[2] + [0, hgt * 0.9], dst[3] + [0, hgt * 0.9]], np.float32)
        M2 = cv2.getPerspectiveTransform(srcq, d2)
        rimg = cv2.warpPerspective(piece[::-1].copy(), M2, (W, H))
        grad = np.linspace(1, 0, ch, dtype=np.float32)[::-1][:, None] ** 2.5 * mask[::-1]
        rm = cv2.warpPerspective(np.ascontiguousarray(grad), M2, (W, H))
        canvas = canvas * (1 - rm[..., None] * reflect) + rimg * rm[..., None] * reflect
    if shadow > 0:
        sm_ = cv2.GaussianBlur(cv2.resize(wm, (W // 4, H // 4)), (0, 0), 10)
        sm_ = cv2.resize(sm_, (W, H))
        canvas = canvas * (1 - sm_[..., None] * shadow * alpha)
    if glow is not None:
        edge = cv2.GaussianBlur(cv2.resize(wm, (W // 4, H // 4)), (0, 0), 6)
        edge = cv2.resize(edge, (W, H))
        canvas = canvas + (edge * (1 - wm))[..., None] * np.asarray(glow)[None, None] * 0.6 * alpha
    a = wm[..., None] * alpha
    return canvas * (1 - a) + warped * a


def full(canvas, img, cam=None, blend='over', alpha=1.0):
    """A full-frame layer with a 2D camera (s scale about centre, x/y offset, r degrees)."""
    if cam:
        s, r = cam.get('s', 1.0), cam.get('r', 0.0)
        M = cv2.getRotationMatrix2D((img.shape[1] / 2, img.shape[0] / 2), r, s)
        M[0, 2] += cam.get('x', 0) + (W - img.shape[1]) / 2
        M[1, 2] += cam.get('y', 0) + (H - img.shape[0]) / 2
        img = cv2.warpAffine(img, M, (W, H), flags=cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT)
    elif img.shape[:2] != (H, W):
        img = cv2.resize(img, (W, H))
    if blend == 'lighten':
        return lighten(canvas, img, alpha)
    if blend == 'screen':
        return screen(canvas, img, alpha)
    if blend == 'add':
        return canvas + img * alpha
    return canvas * (1 - alpha) + img * alpha


# ------------------------------------------------------------------ type

@functools.lru_cache(maxsize=128)
def text_img(txt, font, size, track=0.0, color=(1, 1, 1)):
    """RGBA float image of txt with letter spacing `track` (em), plus a blurred glow alpha."""
    f = ImageFont.truetype(font, size)
    widths = [f.getlength(ch) for ch in txt]
    sp = track * size
    total = int(sum(widths) + sp * (len(txt) - 1) + size * 0.6)
    asc, desc = f.getmetrics()
    hh = int(asc + desc + size * 0.5)
    im = Image.new('L', (total, hh), 0)
    d = ImageDraw.Draw(im)
    x = size * 0.3
    for ch, w in zip(txt, widths):
        d.text((x, size * 0.2), ch, font=f, fill=255)
        x += w + sp
    a = np.asarray(im, np.float32) / 255
    pad = int(size * 0.8)
    a = np.pad(a, pad)
    glow = cv2.GaussianBlur(a, (0, 0), size * 0.22)
    return a, glow


def put_text(canvas, txt, font, size, cx, cy, alpha=1.0, scale=1.0, track=0.0, color=(1, 1, 1), glow=None,
             glow_amt=0.8, wipe=1.0, anchor='c', skew=0.0):
    if alpha <= 0.003:
        return canvas
    a, g = text_img(txt, font, size, track)
    if scale != 1.0:
        a = cv2.resize(a, None, fx=scale, fy=scale, interpolation=cv2.INTER_LINEAR)
        g = cv2.resize(g, (a.shape[1], a.shape[0]), interpolation=cv2.INTER_LINEAR)
    h, w = a.shape
    if wipe < 1.0:  # reveal left to right with a soft edge
        xs = np.linspace(0, 1, w, dtype=np.float32)
        m = np.clip((wipe * 1.2 - xs) / 0.2, 0, 1)[None]
        a, g = a * m, g * m
    x0 = int(cx - (w / 2 if anchor == 'c' else 0 if anchor == 'l' else w))
    y0 = int(cy - h / 2)
    xa, ya, xb, yb = max(0, x0), max(0, y0), min(W, x0 + w), min(H, y0 + h)
    if xa >= xb or ya >= yb:
        return canvas
    sa = a[ya - y0:yb - y0, xa - x0:xb - x0][..., None] * alpha
    sg = g[ya - y0:yb - y0, xa - x0:xb - x0][..., None] * alpha
    roi = canvas[ya:yb, xa:xb]
    if glow is not None:
        roi = roi + sg * np.asarray(glow)[None, None] * glow_amt
    roi = roi * (1 - sa) + sa * np.asarray(color, np.float32)[None, None]
    canvas[ya:yb, xa:xb] = roi
    return canvas


MICH = FONTS + 'michroma.ttf'
SCRIPT = FONTS + 'greatvibes.ttf'
CINZEL = FONTS + 'cinzel-bold.ttf'
LIGHT = GF + 'Poppins-Light.ttf'
SEMI = GF + 'Poppins-SemiBold.ttf'


def caption(canvas, u, dur, word, sub=None, tint=(0.66, 0.55, 0.98), y=H * 0.5, size=104, font=MICH, slam=True, x=W / 2,
            anchor='c', subsize=26, scrim=1.0):
    """A beat-cut caption: slams in (scale 1.3 -> 1, a white flash), tracks wider slowly, fades at the end."""
    if u < 0 or u > dur:
        return canvas
    ain = clamp(u / 0.12)
    if scrim:  # darken a soft band behind the words so they read over anything
        a0 = clamp(u / 0.1) * (1 - sm((u - (dur - 0.16)) / 0.16)) * scrim
        top, bot = int(max(0, y - size * 1.1)), int(min(H, y + size * (1.9 if sub else 1.1)))
        if bot > top:
            prof = np.clip(np.sin(np.linspace(0, np.pi, bot - top, dtype=np.float32)), 0, 1) ** 0.8
            if anchor == 'c':
                xs = slice(0, W)
                hp_ = np.ones(W, np.float32)
            else:
                span = int(size * len(word) * 0.95)
                x0_ = int(x if anchor == 'l' else x - span)
                xx = np.arange(W, dtype=np.float32)
                hp_ = np.clip(1 - np.abs(xx - (x0_ + span / 2)) / (span * 0.75), 0, 1) ** 0.6
                xs = slice(0, W)
            canvas[top:bot] = canvas[top:bot] * (1 - 0.6 * a0 * prof[:, None, None] * hp_[None, :, None])
    aout = 1 - sm((u - (dur - 0.16)) / 0.16)
    sc = lerp(1.28, 1.0, ease_expo(u / 0.22)) if slam else 1.0
    track = 0.16 + 0.05 * (u / dur)
    flash = math.exp(-u / 0.07) if slam else 0
    col = tuple(np.clip(np.array([1, 1, 1]) * 1.0, 0, 1))
    canvas = put_text(canvas, word, font, size, x, y, alpha=ain * aout, scale=sc, track=track, color=col,
                      glow=np.asarray(tint) * (1.4 + 2.5 * flash), glow_amt=0.9, anchor=anchor)
    if sub:
        sa = sm((u - 0.18) / 0.25) * aout
        canvas = put_text(canvas, sub, LIGHT, subsize, x, y + size * 0.95, alpha=sa * 0.85, track=0.42, color=(0.92, 0.92, 0.96),
                          glow=np.asarray(tint), glow_amt=0.35, wipe=ease_out((u - 0.18) / 0.45), anchor=anchor)
    return canvas


# ------------------------------------------------------------------ post

VIGN = None
GRAIN = None


def init_post():
    global VIGN, GRAIN
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    r = np.sqrt(((xx - W / 2) / (W / 2)) ** 2 + ((yy - H / 2) / (H / 2)) ** 2)
    VIGN = (1 - 0.42 * np.clip(r - 0.45, 0, 1) ** 1.6)[..., None].astype(np.float32)
    g = np.random.default_rng(3)
    GRAIN = [cv2.resize(cv2.GaussianBlur(g.standard_normal((H // 2, W // 2)).astype(np.float32), (0, 0), 0.6), (W, H))[..., None] * 0.018
             for _ in range(6)]


def bloom(img, amt=0.55, thr=0.55):
    small = cv2.resize(img, (W // 4, H // 4), interpolation=cv2.INTER_AREA)
    lum = small.max(axis=2, keepdims=True)
    hi = small * np.clip((lum - thr) / (1 - thr), 0, 1)
    b1 = cv2.GaussianBlur(hi, (0, 0), 4)
    b2 = cv2.GaussianBlur(hi, (0, 0), 14)
    return img + cv2.resize(b1 * 0.6 + b2 * 0.8, (W, H)) * amt


def chroma(img, amt):
    if amt < 0.0004:
        return img
    out = img.copy()
    for ch, s in ((0, 1 + amt), (2, 1 - amt)):
        M = cv2.getRotationMatrix2D((W / 2, H / 2), 0, s)
        out[..., ch] = cv2.warpAffine(img[..., ch], M, (W, H), borderMode=cv2.BORDER_REFLECT)
    return out


def glitch(img, T, amt):
    if amt <= 0.01:
        return img
    g = np.random.default_rng(int(T * 60))
    out = img.copy()
    for _ in range(int(6 + 10 * amt)):
        y = g.integers(0, H - 10)
        h = int(g.integers(6, 60))
        dx = int(g.normal(0, 60 * amt))
        out[y:y + h] = np.roll(img[y:y + h], dx, axis=1)
        if g.random() < 0.5:
            out[y:y + h, :, 0] = np.roll(img[y:y + h, :, 0], dx + int(14 * amt), axis=1)
    return out


def letterbox(img, k):
    if k <= 0.001:
        return img
    bh = int(H * 0.12 * k)
    img[:bh] = 0
    img[H - bh:] = 0
    return img


# ------------------------------------------------------------------ the edit

TINT_VOID = THEME['Void']
CW = (247, 31, 1673, 1049)          # the client window in harness footage
LW = (0, 0, 1812, 1110)              # the launcher window
CUTS = []                            # (time, strength, kind) for flashes/chroma/glitch
KICKS = [bar(b, q) for b in list(range(8, 24)) + list(range(30, 46)) for q in range(4)]
IMPACTS = [bar(4), bar(5), bar(6), bar(8), bar(30), bar(46)]

SHOTS = []


def shot(t0, t1, tint=TINT_VOID, cut=0.6, kind='flash'):
    def deco(fn):
        SHOTS.append((t0, t1, fn, tint))
        if cut:
            CUTS.append((t0, cut, kind))
        return fn
    return deco


# ---- intro: the crown in the dark, the motto

@shot(0.0, bar(4), cut=0)
def s_intro(c, u, T):
    s = src('stobl', SV + 'ST-obl.mp4', 0.0)
    img = s.at(u * 0.78)
    push = lerp(1.0, 1.12, ease_io(u / bar(4)))
    c = full(c, img, dict(s=push, y=40 - 60 * ease_io(u / bar(4))), blend='lighten', alpha=sm(u / 1.2))
    c = put_text(c, 'INTRODUCING', LIGHT, 22, W / 2, H * 0.74, alpha=sm((u - bar(1)) / 0.8) * (1 - sm((u - bar(3)) / 0.6)),
                 track=0.9, color=(0.85, 0.85, 0.92), glow=TINT_VOID, glow_amt=0.3)
    c = put_text(c, 'WRAITH  1.7', MICH, 34, W / 2, H * 0.79, alpha=sm((u - bar(1.5)) / 0.8) * (1 - sm((u - bar(3)) / 0.6)),
                 track=0.6, color=(1, 1, 1), glow=TINT_VOID, glow_amt=0.6)
    return c


MOTTO = [('BLOOM.', 'ST-nex.mp4', 1.55, 1.0, THEME['Void']), ('STRIKE.', 'ST-rev.mp4', 0.35, 1.1, THEME['Blood Moon']),
         ('REIGN.', 'ST-obl.mp4', 0.6, 1.0, THEME['Void'])]
for i, (word, clip, start, speed, tint) in enumerate(MOTTO):
    def mk(word=word, clip=clip, start=start, speed=speed, tint=tint, i=i):
        @shot(bar(4 + i), bar(5 + i), tint=tint, cut=0.9)
        def s_motto(c, u, T):
            s = src('m' + clip, SV + clip, start)
            img = s.at(start + u * speed)
            c = full(c, img, dict(s=lerp(1.4, 1.25, ease_out(u / BAR)), y=-40), blend='lighten')
            c = caption(c, u, BAR, word, None, tint=tint, y=H * 0.80, size=150, scrim=0.5)
            return c
    mk()


@shot(bar(7), bar(7, 3.5), cut=0.5, kind='glitch')
def s_build(c, u, T):
    """Eight glimpses, a half beat each: the menu, the picker, the launcher, an explosion."""
    picks = [('M-crystal.mp4', 4.0, 'card', CW), ('I-gild.mp4', 0.75, 'full', None), ('M-picker.mp4', 6.2, 'card', CW),
             (REC + 'L-main.mp4', 2.6, 'card', LW), ('I-sen.mp4', 0.75, 'full', None), ('M-themes.mp4', 8.4, 'card', CW),
             (REC + 'L-gild.mp4', 7.0, 'card', LW)]
    k = min(len(picks) - 1, int(u / (BEAT / 2)))
    lu = u - k * BEAT / 2
    path, st, mode, crop = picks[k]
    path = path if path.startswith('/') else SV + path
    close_all(except_keys=(f'b{k}',))  # one reader at a time
    s = src(f'b{k}', path, st)
    img = s.at(st + lu)
    if mode == 'full':
        return full(c, img, dict(s=1.15 + 0.1 * lu), blend='lighten')
    ry = (-1) ** k * 18
    return card(c, img, crop, dict(ry=lerp(ry, ry * 0.6, lu / 0.25), rx=6, z=lerp(1.05, 0.95, lu / 0.25), w=1300), glow=TINT_VOID * 0.6)


# ---- drop A

@shot(bar(7, 3.5), bar(10), cut=0)
def s_drop(c, u, T):
    det = BEAT / 2
    s = src('blast', SV + 'BL-obl.mp4', 0.64 - det)
    img = s.at(0.64 - det + u)
    if u < det + 1.9:
        c = full(c, img, dict(s=1.0 + 0.05 * clamp(u - det)), blend='lighten')
    if u > det + 0.5:  # the crown comes back behind the logo, crackling
        s2 = src('stobl2', SV + 'ST-obl.mp4', 2.0)
        img2 = s2.at(2.0 + (u - det - 0.5))
        c = full(c, img2 * 0.55, dict(s=1.35, y=-60), blend='lighten', alpha=sm((u - det - 0.5) / 0.6))
    if u >= det:
        v = u - det
        sc = lerp(1.5, 1.0, ease_expo(v / 0.3))
        c = put_text(c, 'Wraith', SCRIPT, 300, W / 2, H * 0.52, alpha=clamp(v / 0.05), scale=sc, color=(1, 1, 1),
                     glow=TINT_VOID * (2.0 + 4 * math.exp(-v / 0.15)), glow_amt=1.0)
        c = put_text(c, 'PVP CLIENT  ·  LAUNCHER  ·  MODELS', LIGHT, 28, W / 2, H * 0.73, alpha=sm((v - 0.5) / 0.4), track=0.5,
                     color=(0.9, 0.9, 0.96), glow=TINT_VOID, glow_amt=0.4, wipe=ease_out((v - 0.5) / 0.7))
    return c


@shot(bar(10), bar(12))
def s_client(c, u, T):
    s = src('mc1', SV + 'M-crystal.mp4', 0.3)
    img = s.at(0.3 + u)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, CW, dict(ry=lerp(38, -6, p), rx=lerp(10, 4, p), rz=lerp(-3, 0, p), z=lerp(1.25, 1.0, p), x=lerp(330, 390, p), w=1100),
             glow=TINT_VOID * 0.7, reflect=0.18)
    c = caption(c, u - 0.1, 2 * BAR - 0.1, 'THE CLIENT', 'FABRIC  1.21.4', y=H * 0.44, size=68, x=100, anchor='l', slam=True)
    return c


@shot(bar(12), bar(14))
def s_crystal(c, u, T):
    s = src('mc2', SV + 'M-crystal.mp4', 3.2)
    img = s.at(3.2 + u)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, CW, dict(ry=lerp(-14, -4, p), rx=lerp(8, 2, p), z=lerp(0.62, 0.55, p), x=lerp(-380, -300, p), y=lerp(160, 120, p), w=1280),
             glow=TINT_VOID * 0.5)
    c = caption(c, u - 0.05, 2 * BAR - 0.05, 'CRYSTAL BOT', 'ONE CLICK  ·  EVERY SETTING', y=H * 0.84, size=66, slam=True)
    return c


@shot(bar(14), bar(16), kind='glitch')
def s_vanilla(c, u, T):
    s = src('mc3', SV + 'M-crystal.mp4', 6.6)
    img = s.at(6.6 + u * 1.25)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, CW, dict(rx=lerp(32, 18, p), ry=lerp(10, -10, p), rz=lerp(4, -2, p), z=lerp(0.9, 0.8, p), y=lerp(190, 150, p), w=1300),
             glow=TINT_VOID * 0.6, reflect=0.12)
    c = caption(c, u - 0.05, 2 * BAR - 0.05, 'TUNED TO VANILLA', 'REAL KEY PRESSES  ·  HUMAN TIMING', y=H * 0.1, size=60)
    return c


@shot(bar(16), bar(18))
def s_models(c, u, T):
    s = src('mp1', SV + 'M-picker.mp4', 3.0)
    img = s.at(3.0 + u * 1.15)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, CW, dict(ry=lerp(-30, -12, p), rx=lerp(4, 8, p), z=lerp(1.0, 0.86, p), x=lerp(-440, -400, p), w=1000),
             glow=TINT_VOID * 0.7, reflect=0.18)
    c = caption(c, u - 0.05, 2 * BAR - 0.05, 'FOUR MODELS', 'FOUR WAYS TO FIGHT', y=H * 0.44, size=64, x=W - 90, anchor='r')
    return c


INTROS = [('NEXUS', 'I-nex.mp4', THEME['Emerald']), ('SENTINEL', 'I-sen.mp4', THEME['Ice']),
          ('REVENANT', 'I-rev.mp4', THEME['Blood Moon']), ('OBLIVION', 'I-obl.mp4', THEME['Void'])]
for i, (name, clip, tint) in enumerate(INTROS):
    def mk(i=i, name=name, clip=clip, tint=tint):
        @shot(bar(18, i * 2), bar(18, i * 2 + 2), tint=tint, cut=0.5, kind='glitch' if i % 2 else 'flash')
        def s_intro_model(c, u, T):
            st = 0.64 - BEAT
            s = src('i' + clip, SV + clip, st)
            img = s.at(st + u)
            c = full(c, img, dict(s=lerp(1.12, 1.0, ease_out(u / (BEAT * 2)))), blend='lighten')
            c = caption(c, u - BEAT, BEAT, name, None, tint=tint, y=H * 0.5, size=120)
            return c
    mk()


@shot(bar(20), bar(22), kind='glitch')
def s_launcher(c, u, T):
    s = src('lm1', REC + 'L-main.mp4', 3.0)
    img = s.at(3.0 + u * 1.1)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, LW, dict(ry=lerp(28, 8, p), rx=lerp(-6, 4, p), z=lerp(1.2, 1.0, p), x=lerp(480, 520, p), w=980), radius=22,
             glow=TINT_VOID * 0.7, reflect=0.16)
    c = caption(c, u - 0.05, 2 * BAR - 0.05, 'THE LAUNCHER', 'EVERY INSTANCE  ·  ONE PLACE', y=H * 0.44, size=64, x=90, anchor='l')
    return c


@shot(bar(22), bar(24), tint=THEME['Gilded Obsidian'])
def s_install(c, u, T):
    s = src('lg1', REC + 'L-gild.mp4', 5.2)
    img = s.at(5.2 + u)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, LW, dict(ry=lerp(-6, 6, p), rx=lerp(14, 6, p), z=lerp(0.95, 0.78, p), y=lerp(30, 0, p), w=1260), radius=22,
             glow=THEME['Gilded Obsidian'] * 0.7)
    c = caption(c, u - 0.35, 2 * BAR - 0.35, 'ONE CLICK', 'INSTALLED', tint=THEME['Gilded Obsidian'], y=H * 0.86, size=70)
    return c


# ---- break: every theme, a half bar each

THEMES = [('WRAITH', 'Wraith', 1.81), ('ICE', 'Ice', 3.11), ('GHOST', 'Ghost', 4.71), ('EMERALD', 'Emerald', 6.31),
          ('BLOOD MOON', 'Blood Moon', 7.91), ('MONOCHROME', 'Monochrome', 9.51), ('GILDED OBSIDIAN', 'Gilded Obsidian', 11.11),
          ('VOID', 'Void', 12.71)]
for i, (label, key, at) in enumerate(THEMES):
    def mk(i=i, label=label, key=key, at=at):
        @shot(bar(24, i * 2), bar(24, i * 2 + 2), tint=THEME[key], cut=0.45)
        def s_theme(c, u, T):
            st = at + 0.45
            s = src('th%d' % i, SV + 'M-themes.mp4', st)
            img = s.at(st + u)
            side = -1 if i % 2 else 1
            p = ease_out(u / (BEAT * 2), 2)
            cam = [dict(ry=lerp(26, 20, p) * side, rx=6, z=lerp(1.08, 1.0, p), x=-side * 230, w=1180),
                   dict(rx=lerp(26, 20, p), ry=0, z=lerp(0.98, 0.92, p), y=90, w=1240),
                   dict(ry=lerp(-8, 8, p) * side, rz=lerp(3, -3, p), z=lerp(0.72, 0.66, p), x=side * 150, y=60, w=1240)][i % 3]
            c = card(c, img, CW, cam, glow=THEME[key] * 0.8, reflect=0.15 if i % 3 == 1 else 0)
            font = CINZEL if key == 'Gilded Obsidian' else MICH
            lw = text_img(label, font, 64, 0.3)[0].shape[1]
            lx = W / 2 + side * 520 if i % 3 == 0 else W / 2
            lx = clamp(lx, lw / 2 + 40, W - lw / 2 - 40)
            c = put_text(c, label, font, 64, lx, H * 0.12 if i % 3 else H * 0.88,
                         alpha=clamp(u / 0.06) * (1 - sm((u - BEAT * 2 + 0.12) / 0.12)), track=0.3 + 0.08 * u,
                         color=(1, 1, 1), glow=THEME[key] * 1.6, glow_amt=0.9)
            return c
    mk()


# ---- build 2: the launcher's themes, faster and faster

@shot(bar(28), bar(29, 3.5), cut=0.5, kind='glitch')
def s_build2(c, u, T):
    edges = [0]
    t = 0
    while t < bar(2) - BEAT / 2:
        step = BEAT if t < BAR else BEAT / 2 if t < BAR + BEAT * 2 else BEAT / 4
        t += step
        edges.append(t)
    k = max(i for i, e in enumerate(edges) if e <= u)
    lu = u - edges[k]
    starts = [30.5, 33.0, 35.5, 38.0, 40.5, 43.0, 31.8, 34.3, 36.8, 39.3, 41.8, 44.3, 32.4, 37.4, 42.4, 45.0]
    st = starts[k % len(starts)]
    close_all(except_keys=(f'b2{k}',))
    s = src(f'b2{k}', REC + 'L-main.mp4', st)
    img = s.at(st + lu)
    side = (-1) ** k
    zoom = lerp(1.0, 0.7, u / bar(2))
    c = card(c, img, LW, dict(ry=side * 16, rx=5, z=zoom + 0.05 * lu, x=side * 60, w=1220), radius=22, glow=TINT_VOID * 0.6)
    c = c + (u / bar(2)) ** 3 * 0.35  # whiting out into the drop
    return c


# ---- drop B: the models

MODELS = [('OBLIVION', 'I-obl.mp4', 'ST-obl.mp4', 'Void', 'LIGHTNING  ·  NO MERCY'),
          ('REVENANT', 'I-rev.mp4', 'ST-rev.mp4', 'Blood Moon', 'BLADES  ·  TRADES FOR THE KILL'),
          ('SENTINEL', 'I-sen.mp4', 'ST-sen.mp4', 'Ice', 'SHIELDS  ·  NEVER CAUGHT OUT'),
          ('NEXUS', 'I-nex.mp4', 'ST-nex.mp4', 'Emerald', 'BALANCE  ·  THE ORIGINAL')]
for i, (name, intro, stage, key, sub) in enumerate(MODELS):
    def mk(i=i, name=name, intro=intro, stage=stage, key=key, sub=sub):
        t0 = bar(30 + i * 2) - (BEAT / 2 if i == 0 else 0)
        @shot(t0, bar(32 + i * 2), tint=THEME[key], cut=0 if i == 0 else 0.8, kind='glitch' if i % 2 else 'flash')
        def s_model(c, u, T):
            det = BEAT / 2 if i == 0 else 0.0
            st = 0.64 - det - (0 if i == 0 else 0.0)
            v = u - det
            if v < BAR * 1.0:
                s = src('dm' + intro, SV + intro, st)
                img = s.at(st + u)
                c = full(c, img, dict(s=lerp(1.1, 1.0, ease_out(max(0, v) / 0.6))), blend='lighten')
            else:
                s = src('ds' + stage, SV + stage, 1.6)
                img = s.at(1.6 + (v - BAR))
                c = full(c, img, dict(s=lerp(1.25, 1.32, (v - BAR) / BAR), y=-140), blend='lighten')
            if v >= 0:
                c = caption(c, v, 2 * BAR - det - 0.02, name, sub, tint=THEME[key], y=H * (0.5 if v < BAR else 0.78), size=130,
                            slam=True)
            return c
    mk()


@shot(bar(38), bar(40), cut=0.8)
def s_grid(c, u, T):
    tiles = [('ST-obl.mp4', 2.2, THEME['Void']), ('ST-rev.mp4', 2.0, THEME['Blood Moon']), ('ST-sen.mp4', 2.0, THEME['Ice']),
             ('ST-nex.mp4', 2.0, THEME['Emerald'])]
    p = ease_io(u / (2 * BAR))
    for k, (clip, st, tint) in enumerate(tiles):
        s = src('g' + clip, SV + clip, st)
        img = s.at(st + u)
        cx = (k % 2) * 2 - 1
        cy = (k // 2) * 2 - 1
        appear = ease_expo((u - k * BEAT / 2) / 0.3)
        if appear <= 0:
            continue
        cam = dict(x=cx * 470 * lerp(1.0, 1.06, p), y=cy * 265 * lerp(1.0, 1.06, p), z=lerp(1.0, 0.94, p) / max(0.01, appear) ** 0.2,
                   ry=lerp(-8, 8, p), rx=lerp(6, -4, p), w=900)
        c = card(c, img, (240, 60, 1680, 870), cam, radius=26, glow=tint * 0.9, shadow=0.5, alpha=appear)
    c = caption(c, u - 0.2, 2 * BAR - 0.2, 'FOUR MINDS', 'ONE SET OF VANILLA LIMITS', y=H * 0.5, size=78)
    return c


@shot(bar(40), bar(42), kind='glitch')
def s_lpicker(c, u, T):
    s = src('lp', REC + 'L-main.mp4', 13.6)
    img = s.at(13.6 + u * 2.0)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, LW, dict(ry=lerp(-24, 10, p), rx=lerp(8, 2, p), z=lerp(0.86, 0.8, p), x=lerp(-40, 40, p), w=1260), radius=22,
             glow=TINT_VOID * 0.8, reflect=0.16)
    c = caption(c, u - 0.1, 2 * BAR - 0.1, 'PICK YOURS', None, y=H * 0.12, size=70)
    return c


CELE = [(REC + 'L-blood.mp4', 6.11, THEME['Blood Moon']), (REC + 'L-ice.mp4', 6.03, THEME['Ice']), (REC + 'L-gild.mp4', 5.78, THEME['Gilded Obsidian'])]
for i, (path, click, tint) in enumerate(CELE):
    def mk(i=i, path=path, click=click, tint=tint):
        d = bar(2) / 3
        @shot(bar(42) + i * d, bar(42) + (i + 1) * d, tint=tint, cut=0.7, kind='glitch' if i == 1 else 'flash')
        def s_cele(c, u, T):
            st = click + 0.15
            s = src(f'ce{i}', path, st)
            img = s.at(st + u * 1.1)
            side = (-1) ** i
            c = card(c, img, LW, dict(ry=side * lerp(14, 6, u / d), rx=6, z=lerp(0.9, 0.8, u / d), w=1260), radius=22, glow=tint * 0.9)
            return c
    mk()


@shot(bar(44), bar(46), tint=THEME['Gilded Obsidian'])
def s_gild(c, u, T):
    s = src('gd', SV + 'M-gild.mp4', 6.4)
    img = s.at(6.4 + u * 1.2)
    p = ease_io(u / (2 * BAR))
    c = card(c, img, CW, dict(ry=lerp(20, -4, p), rx=lerp(14, 6, p), z=lerp(1.0, 0.86, p), x=lerp(520, 470, p), w=1000),
             glow=THEME['Gilded Obsidian'] * 0.9, reflect=0.2)
    c = caption(c, u - 0.1, 2 * BAR - 0.1, 'GILDED OBSIDIAN', 'EIGHT THEMES', tint=THEME['Gilded Obsidian'], y=H * 0.44, size=58,
                font=CINZEL, x=80, anchor='l')
    return c


# ---- outro

@shot(bar(46), bar(50) + 1.0, cut=1.0)
def s_outro(c, u, T):
    s = src('out', SV + 'ST-obl.mp4', 1.2)
    img = s.at(1.2 + u * 0.75)
    fade = 1 - sm((u - bar(3, 2)) / (BAR * 0.5 + 1.0))
    c = full(c, img, dict(s=lerp(1.0, 1.08, u / bar(4)), y=-170), blend='lighten', alpha=fade)
    c = put_text(c, 'Wraith', SCRIPT, 230, W / 2, H * 0.62, alpha=sm(u / 0.25) * fade, scale=lerp(1.25, 1.0, ease_expo(u / 0.5)),
                 glow=TINT_VOID * (1.8 + 3 * math.exp(-u / 0.2)), glow_amt=1.0)
    words = ['BLOOM.', 'STRIKE.', 'REIGN.']
    for k, wd in enumerate(words):
        a = sm((u - BAR * 0.5 - k * BEAT) / 0.2) * fade
        c = put_text(c, wd, MICH, 38, W / 2 + (k - 1) * 420, H * 0.78, alpha=a, track=0.3, glow=TINT_VOID * 1.5, glow_amt=0.8)
    c = put_text(c, 'PVP CLIENT  ·  LAUNCHER  ·  1.7', LIGHT, 22, W / 2, H * 0.86, alpha=sm((u - BAR * 1.6) / 0.6) * fade, track=0.6,
                 color=(0.8, 0.8, 0.88), glow=TINT_VOID, glow_amt=0.3)
    return c


# ------------------------------------------------------------------ frame

def shot_at(T):
    for t0, t1, fn, tint in SHOTS:
        if t0 <= T < t1:
            return t0, t1, fn, tint
    return None


def frame(T):
    sh = shot_at(T)
    if sh is None:
        return np.zeros((H, W, 3), np.float32)
    t0, t1, fn, tint = sh
    energy = 1.0 + 0.6 * sum(math.exp(-(T - k) / 0.15) for k in KICKS if 0 <= T - k < 0.6)
    c = background(T, tint, energy * (0.6 if T < bar(4) else 1.0))
    c = fn(c, T - t0, T)
    # beat-driven camera: a small zoom kick on every kick, shake on impacts
    pulse = sum(0.014 * math.exp(-(T - k) / 0.09) for k in KICKS if 0 <= T - k < 0.4)
    sh_amt = sum(14 * math.exp(-(T - k) / 0.1) for k in IMPACTS if 0 <= T - k < 0.5)
    if pulse > 0.0005 or sh_amt > 0.3:
        g = np.random.default_rng(int(T * 90))
        M = cv2.getRotationMatrix2D((W / 2, H / 2), g.normal(0, 0.15) * sh_amt / 14, 1 + pulse)
        M[0, 2] += g.normal(0, 1) * sh_amt
        M[1, 2] += g.normal(0, 1) * sh_amt
        c = cv2.warpAffine(c, M, (W, H), borderMode=cv2.BORDER_REFLECT)
    # cuts: a flash, a chromatic split, sometimes a glitch
    ca, fl, gl = 0.0, 0.0, 0.0
    for t, s, kind in CUTS:
        d = T - t
        if 0 <= d < 0.4:
            ca += 0.012 * s * math.exp(-d / 0.08)
            if kind == 'flash':
                fl += 0.5 * s * math.exp(-d / 0.06)
            else:
                gl += s * (1 if d < 0.1 else 0)
                fl += 0.18 * s * math.exp(-d / 0.05)
    for k in IMPACTS:
        d = T - k
        if 0 <= d < 0.5:
            ca += 0.01 * math.exp(-d / 0.1)
            fl += 0.55 * math.exp(-d / 0.07)
    ca += sum(0.003 * math.exp(-(T - k) / 0.06) for k in KICKS if 0 <= T - k < 0.3)
    c = glitch(c, T, gl)
    c = chroma(c, ca)
    c = bloom(c, 0.5)
    if fl > 0.003:
        c = c + fl * (0.75 + 0.25 * np.asarray(tint))[None, None]
    c = c * VIGN
    c = c + GRAIN[int(T * FPS) % len(GRAIN)]
    # letterbox in the intro and outro
    lb = (1 - sm((T - bar(7, 3.5)) / 0.05)) if T < bar(8) else sm((T - bar(46)) / BAR) if T > bar(46) else 0
    c = letterbox(np.clip(c, 0, 1), lb)
    return c


def render(out, t_from=0.0, t_to=None):
    init_post()
    t_to = t_to or bar(50) + 1.0
    n0, n1 = int(round(t_from * FPS)), int(round(t_to * FPS))
    ff = subprocess.Popen(['ffmpeg', '-y', '-v', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{W}x{H}', '-r', str(FPS),
                           '-i', '-', '-c:v', 'libx264', '-preset', 'medium', '-crf', '16', '-pix_fmt', 'yuv420p', out],
                          stdin=subprocess.PIPE)
    cur = None
    import time
    t_start = time.time()
    for i in range(n0, n1):
        T = i / FPS
        sh = shot_at(T)
        key = sh[2] if sh else None
        if key is not cur:  # a new shot: close the readers the last one opened
            close_all()
            cur = key
        img = frame(T)
        ff.stdin.write((img * 255 + 0.5).astype(np.uint8).tobytes())
        if i % 60 == 0:
            el = time.time() - t_start
            print(f'{T:6.2f}s  {el:6.0f}s elapsed', flush=True)
    ff.stdin.close()
    ff.wait()
    close_all()


def stills(ts, outdir):
    init_post()
    os.makedirs(outdir, exist_ok=True)
    for T in ts:
        close_all()
        img = frame(T)
        Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8)).save(f'{outdir}/s{T:06.2f}.png')
        close_all()


if __name__ == '__main__':
    if '--stills' in sys.argv:
        ts = [float(x) for x in sys.argv[sys.argv.index('--stills') + 1].split(',')]
        stills(ts, sys.argv[1])
    else:
        a = sys.argv[2:]
        render(sys.argv[1], float(a[0]) if a else 0.0, float(a[1]) if len(a) > 1 else None)
