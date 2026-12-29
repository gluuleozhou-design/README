"""The pieces that matter in a crystal fight, drawn from scratch."""
import json
import math

import numpy as np
from PIL import Image, ImageDraw

from .blocks import S
from .palette import CYAN, PERIWINKLE

OBSIDIAN, EDGE, CORNER = (13, 12, 25), (54, 50, 92), (112, 116, 178)


def rgba(size, c=(0, 0, 0, 0)):
    im = Image.new("RGBA", size, c if len(c) == 4 else (*c, 255))
    return im, ImageDraw.Draw(im)


# ---- obsidian ------------------------------------------------------------------------------------------------

def obsidian():
    im, d = rgba((S, S), OBSIDIAN)
    d.rectangle([0, 0, S - 1, S - 1], outline=EDGE)
    for x, y, sx, sy in ((0, 0, 1, 1), (S - 1, 0, -1, 1), (0, S - 1, 1, -1), (S - 1, S - 1, -1, -1)):
        d.line([(x, y), (x + 3 * sx, y)], fill=CORNER)
        d.line([(x, y), (x, y + 3 * sy)], fill=CORNER)
    return im


def crying_obsidian():
    im = obsidian()
    d = ImageDraw.Draw(im)
    for x, y, h in ((5, 4, 11), (11, 13, 14), (17, 3, 8), (22, 12, 12), (27, 5, 9), (6, 21, 7), (17, 20, 8)):
        d.rectangle([x, y, x + 1, y + h], fill=(132, 62, 232))
        d.rectangle([x, y + h - 2, x + 1, y + h], fill=(186, 132, 255))
    return im


# ---- respawn anchor ------------------------------------------------------------------------------------------
# 16x16 pixel art. '*' is the charge ring with its feet: black when empty, lit from the first charge on, since one
# charge is all it takes to detonate. The other letters are shades, light to dark.

SHADES = {"a": (54, 88, 156), "b": (41, 68, 126), "c": (30, 50, 96), "d": (22, 37, 72), "e": (16, 27, 53),
          "f": (11, 19, 39), "g": (7, 12, 25), "t": (92, 124, 176), "u": (60, 86, 130)}
ANCHOR_SIDE = """
abbabbabbabbabba
bcdccdccddccdccb
deedeeddeedeedee
****************
ttu**********utt
edtu********utde
fedtu******utdef
efedtu****utdefe
fefedtuuuutdefef
efefedttttdefefe
fefefeddddefefef
tufefeddddefefut
*tufefeddefefut*
**tefceffecfet**
**tfedceecdeft**
**ugfeddddefgu**
"""
ANCHOR_FRAME = """
abbabbabbabbabba
bcdccdccddccdccb
bd............db
ac............ca
bc............cb
bd............da
ac............cb
bd............db
ad............cb
bc............da
bc............cb
ad............ca
bc............db
ac............cb
bccdccddccdccdcb
abbabbabbabbabba
"""
ANCHOR_BOTTOM = """
fefefgffeefgfefe
eddcddcddcddcdde
fdeefeefefeefedf
ecefffgfffgfeece
fdefddedeeddfedf
edffdeffefedffde
feefeffgfgfeeffe
fdgfefgggfgefgdf
ecfgeffgggfefgce
fdeffegfgffeffdf
feffdefeffedefef
edefddeededdfede
fceefffgfffgfecf
edfeefeefefeefde
fdcddcddcddcddcf
efefgfeffegfefef
"""


def ring_light(y):
    """Brightest along the band, easing toward the bottom of the V and of the feet."""
    k = (y - 3) / 5 if y < 10 else (y - 11) / 5
    return tuple(round(a + (b - a) * k) for a, b in zip((176, 228, 255), (70, 152, 255)))


def pixels(art, special):
    im, _ = rgba((16, 16))
    for y, row in enumerate(art.split()):
        for x, ch in enumerate(row):
            im.putpixel((x, y), (*(SHADES[ch] if ch in SHADES else special(x, y)), 255))
    return im


def anchor_side(charged):
    return pixels(ANCHOR_SIDE, lambda x, y: ring_light(y) if charged else (5, 8, 15) if (x + y) % 3 else (9, 13, 23))


def anchor_top(charged, frames=16):
    if not charged:
        return pixels(ANCHOR_FRAME, lambda x, y: (5, 8, 15) if (x * 3 + y) % 5 else (9, 13, 23))
    # Mostly dark, with two thin glowing arms turning inward
    levels = ((8, 15, 34), (12, 23, 52), (22, 44, 92), (42, 88, 172), (84, 154, 240), (172, 226, 255))
    out = Image.new("RGBA", (16, 16 * frames))
    for f in range(frames):
        def swirl(x, y):
            dx, dy = x - 7.5, y - 7.5
            r = math.hypot(dx, dy)
            arm = (math.sin(2 * math.atan2(dy, dx) + r * 0.95 - 2 * math.pi * f / frames) + 1) / 2
            return levels[min(5, int(arm ** 2.2 * 6 * min(1, 1.25 - r / 14)))]

        out.paste(pixels(ANCHOR_FRAME, swirl), (0, 16 * f))
    return out


# ---- crystal -------------------------------------------------------------------------------------------------

U = 9  # pixels per model unit (64x32 units). 576x288 is a size only this texture has; see GLOW in pack.py


GRADIENT = ((204, 250, 255), (70, 214, 255), (34, 118, 255), (28, 44, 206))  # ice, cyan, azure, deep blue


def ramp(t, colors):
    """Colors evenly spaced along t = 0..1, blended in between."""
    at = np.linspace(0, 1, len(colors))
    return np.stack([np.interp(t, at, [c[i] for c in colors]) for i in range(3)], -1).round().astype("uint8")


def crystal():
    """A wire cube. The gradient runs through the cube from one corner to the opposite one, so it has no seams."""
    n, width = 8 * U, 3
    t, s = np.mgrid[0:n, 0:n] / (n - 1)
    line = np.minimum(np.minimum(s, 1 - s), np.minimum(t, 1 - t)) * (n - 1) < width
    im = np.zeros((32 * U, 64 * U, 4), "uint8")
    # Where each pixel (s across, t down) of a face sits in the cube, summed over its three directions
    for ux, uy, where in ((8, 0, s + 1 - t), (16, 0, s + 1 + 1 - t), (0, 8, 1 - s + t), (8, 8, s + t),
                          (16, 8, 1 + s + t), (24, 8, 1 - s + t + 1)):
        im[uy * U:uy * U + n, ux * U:ux * U + n] = np.dstack([ramp(where / 3, GRADIENT), line * 255]) * line[..., None]
    im = Image.fromarray(im, "RGBA")  # the core at (32, 0) stays empty
    # Stand under naturally generated crystals
    d = ImageDraw.Draw(im)
    for x0, y0, w, h in ((12, 16, 12, 12), (24, 16, 12, 12), *((i * 12, 28, 12, 4) for i in range(4))):
        d.rectangle([x0 * U, y0 * U, (x0 + w) * U - 1, (y0 + h) * U - 1], fill=OBSIDIAN, outline=PERIWINKLE, width=2)
    return im


def crystal_icon(v):
    """The vanilla icon, pixel for pixel, in the crystal's colors: gradient frame, blue gem, glowing heart."""
    a = np.asarray(v.image("textures/item/end_crystal.png").convert("RGBA")).astype(int)
    y, x = np.mgrid[0:16, 0:16]
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    frame, heart = g > r, r > b + 60
    light = a[..., :3] @ (0.299, 0.587, 0.114)
    gem = ramp((light - 60) / 150, ((22, 52, 168), (36, 112, 246), (92, 186, 255), (190, 240, 255)))
    out = np.where(frame[..., None], ramp((x + y - 2) / 26, GRADIENT), gem)
    out[heart] = (24, 78, 226)
    return Image.fromarray(np.dstack([out, a[..., 3]]).astype("uint8") * (a[..., 3:] > 0), "RGBA")


# ---- totem ---------------------------------------------------------------------------------------------------

def totem(v):
    """The vanilla totem, pixel for pixel, washed in blue. Light and dark stay where they were."""
    a = np.asarray(v.image("textures/item/totem_of_undying.png")).astype(float)
    light = a[..., :3] @ (0.299, 0.587, 0.114)
    ramp = ((16, 36, 104), (46, 100, 214), (112, 180, 255), (228, 245, 255))
    blue = np.dstack([np.interp(light, (30, 95, 165, 240), [c[i] for c in ramp]) for i in range(3)])
    a[..., :3] = a[..., :3] * 0.22 + blue * 0.78
    a[a[..., 3] == 0] = 0
    return Image.fromarray(a.round().astype("uint8"), "RGBA")


# ---- fire ----------------------------------------------------------------------------------------------------

def flat_fire(top, bottom):
    """A straight strip along the ground: on a floor it reads as a thin square outline."""
    im, d = rgba((S, S))
    d.line([(0, S - 2), (S - 1, S - 2)], fill=(*top, 255))
    d.line([(0, S - 1), (S - 1, S - 1)], fill=(*bottom, 255))
    return im


def build(v):
    blank = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    anim = {"animation": {"frametime": 3}}
    out = {
        "textures/block/obsidian.png": obsidian(),
        "textures/block/crying_obsidian.png": crying_obsidian(),
        "textures/block/respawn_anchor_top.png": anchor_top(True),
        "textures/block/respawn_anchor_top.png.mcmeta": anim,
        "textures/block/respawn_anchor_top_off.png": anchor_top(False),
        "textures/block/respawn_anchor_bottom.png": pixels(ANCHOR_BOTTOM, None),
        "textures/entity/end_crystal/end_crystal.png": crystal(),
        "textures/item/end_crystal.png": crystal_icon(v),
        "textures/item/totem_of_undying.png": totem(v),
        "textures/block/fire_0.png": flat_fire((206, 236, 255), (84, 162, 255)),
        "textures/block/fire_1.png": blank,  # this sprite is the on-screen fire
        "textures/block/soul_fire_0.png": flat_fire((225, 255, 255), CYAN),
        "textures/block/soul_fire_1.png": flat_fire((225, 255, 255), CYAN),
    }
    for i in range(5):
        out[f"textures/block/respawn_anchor_side{i}.png"] = anchor_side(i > 0)
    # Fire blocks used both sprites; point them all at the visible one.
    for n in v.names("models/block/"):
        text = v.read(n).decode()
        if "block/fire_1" in text:
            out[n] = json.loads(text.replace("block/fire_1", "block/fire_0"))
    return out
