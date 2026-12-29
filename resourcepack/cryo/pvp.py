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


def vgrad(im, box, top, bottom):
    """Vertical gradient fill of an inclusive box."""
    d = ImageDraw.Draw(im)
    x0, y0, x1, y1 = box
    for y in range(y0, y1 + 1):
        d.line([(x0, y), (x1, y)], fill=(*mix(top, bottom, (y - y0) / max(1, y1 - y0)), 255))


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

SHADES = {"a": (84, 60, 128), "b": (66, 46, 104), "c": (49, 35, 80), "d": (36, 27, 60), "e": (26, 20, 45),
          "f": (19, 15, 34), "g": (12, 9, 22), "t": (102, 92, 142), "u": (70, 62, 104)}
ANCHOR_SIDE = """
baababbaabbabaab
abbabbabbabbabba
bcbbcbccccbcbbcb
cdccdcddddcdccdc
****************
ttu**********utt
edtu********utde
fedtu******utdef
efedtu****utdefe
fefedtuuuutdefef
efefedttttdefefe
tufefeddddefefut
*tufefeddefefut*
**tefceffecfet**
**tfedceecdeft**
**ugfeddddefgu**
"""
ANCHOR_FRAME = """
baababbaabbabaab
abccbccbbccbccba
acdedeeddeededca
bce..........ecb
abd..........dba
bce..........eca
bbd..........dcb
ace..........eba
abe..........dca
bcd..........ebb
ace..........dcb
abd..........eba
bce..........dca
acdedeeddeededcb
abccbccbbccbccba
baabbabaabbaabab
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
    k = (y - 4) / 5 if y < 10 else (y - 11) / 5
    return tuple(round(a + (b - a) * k) for a, b in zip((210, 192, 255), (160, 132, 246)))


def pixels(art, special):
    im, _ = rgba((16, 16))
    for y, row in enumerate(art.split()):
        for x, ch in enumerate(row):
            im.putpixel((x, y), (*(SHADES[ch] if ch in SHADES else special(x, y)), 255))
    return im


def anchor_side(charged):
    return pixels(ANCHOR_SIDE, lambda x, y: ring_light(y) if charged else (8, 6, 14) if (x + y) % 3 else (13, 10, 21))


def anchor_top(charged, frames=16):
    if not charged:
        return pixels(ANCHOR_FRAME, lambda x, y: (8, 6, 14) if (x * 3 + y) % 5 else (13, 10, 21))
    # Mostly dark, with two thin glowing arms turning inward
    levels = ((17, 12, 34), (24, 17, 48), (42, 29, 82), (84, 62, 152), (138, 110, 226), (190, 168, 255))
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


def wire_face(size, corner, middle, width):
    """Square frame whose color eases from the corners to the middle of each edge."""
    a = np.zeros((size, size, 4), "uint8")
    y, x = np.mgrid[0:size, 0:size]
    along = np.minimum(np.minimum(x, size - 1 - x), np.minimum(y, size - 1 - y)) < width
    pos = np.where(np.minimum(x, size - 1 - x) < width, y, x) / (size - 1)
    t = np.sin(np.pi * pos)[..., None] ** 1.5
    a[..., :3] = (np.array(corner) * (1 - t) + np.array(middle) * t).round()
    a[..., 3] = along * 255
    return a


LINE, LINE_MID = (164, 218, 255), (72, 146, 255)


def crystal():
    n = 8 * U
    glass = wire_face(n, LINE, LINE_MID, 2)
    im = np.zeros((32 * U, 64 * U, 4), "uint8")
    for ux, uy in ((8, 0), (16, 0), (0, 8), (8, 8), (16, 8), (24, 8)):
        im[uy * U:uy * U + n, ux * U:ux * U + n] = glass
    im = Image.fromarray(im, "RGBA")  # the core at (32, 0) stays empty
    # Stand under naturally generated crystals
    d = ImageDraw.Draw(im)
    for x0, y0, w, h in ((12, 16, 12, 12), (24, 16, 12, 12), *((i * 12, 28, 12, 4) for i in range(4))):
        d.rectangle([x0 * U, y0 * U, (x0 + w) * U - 1, (y0 + h) * U - 1], fill=OBSIDIAN, outline=PERIWINKLE, width=2)
    return im


def crystal_icon():
    """Inventory icon: the same wire cube seen corner-on."""
    k, c = 8, 16 * 8
    ring = [(c + 14.2 * k * math.cos(math.radians(a)), c + 14.2 * k * math.sin(math.radians(a)))
            for a in range(-90, 270, 60)]
    out, _ = rgba((32, 32))
    for lines, color in (([[(c, c), ring[i]] for i in (1, 3, 5)], LINE_MID), ([ring + ring[:2]], LINE)):
        mask = Image.new("L", (32 * k, 32 * k))
        for pts in lines:
            ImageDraw.Draw(mask).line(pts, fill=255, width=2 * k, joint="curve")
        out.paste((*color, 255), (0, 0), mask.resize((32, 32), Image.BOX).point(lambda a: 255 * (a > 110)))
    return out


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
        "textures/item/end_crystal.png": crystal_icon(),
        "textures/item/totem_of_undying.png": totem(v),
        "textures/block/fire_0.png": flat_fire((255, 255, 255), (214, 190, 255)),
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
