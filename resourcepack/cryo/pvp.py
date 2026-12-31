"""The pieces that matter in a crystal fight, drawn from scratch."""
import json
import math

import numpy as np
from PIL import Image, ImageDraw

from .blocks import S
from .palette import CYAN, PERIWINKLE, turned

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
# 16x16 pixel art, as flat as the other blocks. '*' is the charge ring with its feet: black when empty, lit from the first charge on, since one
# charge is all it takes to detonate. The other letters are shades, light to dark.

SHADES = {"a": (68, 88, 128), "b": (53, 68, 102), "c": (38, 50, 77), "d": (28, 37, 58), "m": (31, 41, 65), "e": (20, 27, 43),
          "f": (14, 19, 31), "u": (71, 87, 116)}
EMPTY = (6, 9, 17)
ANCHOR_SIDE = """
abbbbabbbbabbbba
dddcddddddddcddd
****************
uuuuu******uuuuu
feeeuu****uueeef
emeeeuu**uueeeme
eemeeeuuuueeemee
eeemeeeeeeeemeee
feeemeeeeeemeeef
eeeeemeeeemeeeee
eefeeemccmeeefee
eeeeeeeffeeeeeee
eeeefeeeeeefeeee
ueeeeeeffeeeeeeu
*ueemeeeeeemeeu*
**ueefeeeefeeu**
"""
ANCHOR_FRAME = """
abbbbabbbbabbbba
bddddddddddddddb
bd............db
bd............db
bd............db
bd............db
bd............db
bd............db
bd............db
bd............db
bd............db
bd............db
bd............db
bd............db
bddddddddddddddb
bbbbbbbbbbbbbbbb
"""
ANCHOR_BOTTOM = """
dddddddddddddddd
deeeeeeeeeeeeeed
deeeeeeeeeeeeeed
deeeeeeeeeeeeeed
deeeffffffffeeed
deeeffffffffeeed
deeeffffffffeeed
deeeffffffffeeed
deeeffffffffeeed
deeeffffffffeeed
deeeffffffffeeed
deeeffffffffeeed
deeeeeeeeeeeeeed
deeeeeeeeeeeeeed
deeeeeeeeeeeeeed
dddddddddddddddd
"""


def ring_light(y):
    """Brightest along the band, easing toward the bottom of the V and of the feet."""
    k = (y - 2) / 4 if y < 10 else (y - 11) / 4
    return tuple(round(a + (b - a) * k) for a, b in zip((212, 240, 255), (94, 168, 255)))


def pixels(art, special):
    im, _ = rgba((16, 16))
    for y, row in enumerate(art.split()):
        for x, ch in enumerate(row):
            im.putpixel((x, y), (*(SHADES[ch] if ch in SHADES else special(x, y)), 255))
    return im


def anchor_side(charged):
    return pixels(ANCHOR_SIDE, lambda x, y: ring_light(y) if charged else EMPTY)


def anchor_top(charged, frames=16):
    if not charged:
        return pixels(ANCHOR_FRAME, lambda x, y: EMPTY)
    # Mostly dark, with two thin glowing arms turning inward
    levels = ((10, 14, 26), (16, 22, 40), (30, 43, 72), (55, 88, 146), (104, 163, 236), (202, 235, 255))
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


GRADIENT = ((238, 250, 255), (166, 222, 255), (88, 168, 255), (46, 100, 228))  # white ice to blue


def ramp(t, colors):
    """Colors evenly spaced along t = 0..1, blended in between."""
    at = np.linspace(0, 1, len(colors))
    return np.stack([np.interp(t, at, [c[i] for c in colors]) for i in range(3)], -1).round().astype("uint8")


def crystal():
    """Wire cubes inside each other. The game draws the glass twice and the core once, each smaller than the last.
    The gradient runs through a cube from one corner to the opposite one, so it has no seams."""
    n = 8 * U
    t, s = np.mgrid[0:n, 0:n] / (n - 1)
    edge = (np.minimum(np.minimum(s, 1 - s), np.minimum(t, 1 - t)) * (n - 1)).round()
    im = np.zeros((32 * U, 64 * U, 4), "uint8")
    # Where each pixel (s across, t down) of a face sits in the cube, summed over its three directions
    for ux, uy, where in ((8, 0, s + 1 - t), (16, 0, s + 1 + 1 - t), (0, 8, 1 - s + t), (8, 8, s + t),
                          (16, 8, 1 + s + t), (24, 8, 1 - s + t + 1)):
        # The core is thinner, and its gradient runs the other way so that it stands out from the glass around it
        for core, width, along in ((0, 3, where / 3), (32, 2, 1 - where / 3)):
            line = edge < width
            x = (core + ux) * U
            im[uy * U:uy * U + n, x:x + n] = np.dstack([ramp(along, GRADIENT), line * 255]) * line[..., None]
    im = Image.fromarray(im, "RGBA")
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
    gem = ramp((light - 60) / 150, ((58, 88, 152), (106, 150, 216), (172, 208, 244), (238, 249, 255)))
    out = np.where(frame[..., None], ramp((x + y - 2) / 26, GRADIENT), gem)
    out[heart] = (36, 104, 236)
    return Image.fromarray(np.dstack([out, a[..., 3]]).astype("uint8") * (a[..., 3:] > 0), "RGBA")


# ---- totem ---------------------------------------------------------------------------------------------------

def totem(v):
    """The vanilla totem, pixel for pixel, turned to ice. Light and dark stay where they were."""
    a = np.asarray(v.image("textures/item/totem_of_undying.png")).astype(float)
    light = a[..., :3] @ (0.299, 0.587, 0.114)
    ramp = ((34, 50, 98), (88, 122, 182), (166, 200, 236), (242, 250, 255))
    blue = np.dstack([np.interp(light, (30, 95, 165, 240), [c[i] for c in ramp]) for i in range(3)])
    eyes = (a[..., 1] > a[..., 0] + 40)[..., None]  # these keep some of their green, so it still reads as a totem
    keep = np.where(eyes, 0.6, 0.1)
    a[..., :3] = a[..., :3] * keep + blue * (1 - keep)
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
        "textures/block/fire_0.png": flat_fire((236, 247, 255), (134, 188, 250)),
        "textures/block/fire_1.png": blank,  # this sprite is the on-screen fire
        "textures/block/soul_fire_0.png": flat_fire((225, 255, 255), CYAN),
        "textures/block/soul_fire_1.png": flat_fire((225, 255, 255), CYAN),
    }
    for i in range(5):
        out[f"textures/block/respawn_anchor_side{i}.png"] = anchor_side(i > 0)
    for n, x in out.items():
        if isinstance(x, Image.Image) and "obsidian" not in n:
            out[n] = turned(x)
    # Fire blocks used both sprites; point them all at the visible one.
    for n in v.names("models/block/"):
        text = v.read(n).decode()
        if "block/fire_1" in text:
            out[n] = json.loads(text.replace("block/fire_1", "block/fire_0"))
    return out
