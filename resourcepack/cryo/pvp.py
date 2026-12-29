"""The pieces that matter in a crystal fight, drawn from scratch."""
import json
import math

import numpy as np
from PIL import Image, ImageDraw

from .blocks import S, fluid
from .palette import AZURE, CYAN, ICE, PERIWINKLE, VIOLET, frost

OBSIDIAN, EDGE, CORNER = (13, 12, 25), (54, 50, 92), (112, 116, 178)
ANCHOR, RING_TRIM, RING_LIT, RING_OFF = (22, 18, 36), (54, 50, 92), (182, 158, 255), (5, 4, 10)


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

def obsidian(fill=OBSIDIAN):
    im, d = rgba((S, S), fill)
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
# Built on the obsidian block so it belongs with it. The V-shaped ring is the only signal: black when empty, lit
# from the first charge on, since one charge is all it takes to detonate.

def anchor_side(charged):
    im = obsidian(ANCHOR)
    d = ImageDraw.Draw(im)
    for grow, c in ((1, RING_TRIM), (0, RING_LIT if charged else RING_OFF)):
        d.rectangle([0, 7 - grow, S - 1, 10 + grow], fill=c)
        d.polygon([(7 - grow, 10), (24 + grow, 10), (18 + grow, 17 + grow), (13 - grow, 17 + grow)], fill=c)
    return im


def anchor_top(charged):
    def framed(im):
        block = obsidian(ANCHOR)
        ImageDraw.Draw(block).rectangle([4, 4, S - 5, S - 5], fill=RING_TRIM)
        block.paste(im.crop((5, 5, S - 5, S - 5)), (5, 5))
        return block

    if not charged:
        return framed(rgba((S, S), RING_OFF)[0])
    strip = fluid(S, 16, (104, 78, 196), RING_LIT)
    out = Image.new("RGBA", strip.size)
    for y in range(0, strip.height, S):
        out.paste(framed(strip.crop((0, y, S, y + S))), (0, y))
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


def crystal():
    n = 8 * U
    glass = wire_face(n, (255, 255, 255), (166, 180, 255), 2)
    core = wire_face(n, CYAN, VIOLET, 2)
    y, x = np.mgrid[0:n, 0:n] - (n - 1) / 2
    r = abs(x) + abs(y)
    gem = r <= 19
    t = np.clip(r / 19, 0, 1)[..., None]
    col = np.where(t < 0.45, np.array((255, 255, 255)) * 1.0,
                   np.array(ICE) * (1 - (t - 0.45) / 0.55) + np.array(AZURE) * ((t - 0.45) / 0.55))
    core[gem, :3] = col[gem].round()
    core[gem, 3] = 255
    im = np.zeros((32 * U, 64 * U, 4), "uint8")
    for tile, ox in ((glass, 0), (core, 32)):
        for ux, uy in ((8, 0), (16, 0), (0, 8), (8, 8), (16, 8), (24, 8)):
            px, py = (ox + ux) * U, uy * U
            im[py:py + n, px:px + n] = tile
    im = Image.fromarray(im, "RGBA")
    # Stand under naturally generated crystals
    d = ImageDraw.Draw(im)
    for x0, y0, w, h in ((12, 16, 12, 12), (24, 16, 12, 12), *((i * 12, 28, 12, 4) for i in range(4))):
        d.rectangle([x0 * U, y0 * U, (x0 + w) * U - 1, (y0 + h) * U - 1], fill=OBSIDIAN, outline=PERIWINKLE, width=2)
    return im


def crystal_icon():
    """Inventory icon: the same wire cube seen corner-on, with the glowing gem inside."""
    k = 8
    im, d = rgba((32 * k, 32 * k))
    c = 15.5 * k + k / 2
    hexagon = [(c + 14.2 * k * math.cos(math.radians(a)), c + 14.2 * k * math.sin(math.radians(a)))
               for a in range(-90, 270, 60)]
    for i in (0, 2, 4):
        d.line([(c, c), hexagon[i]], fill=(*PERIWINKLE, 255), width=int(1.0 * k))
    d.line(hexagon + hexagon[:2], fill=(255, 255, 255, 255), width=int(1.3 * k), joint="curve")
    for r, col in ((7.6, VIOLET), (6.2, AZURE), (4.4, CYAN), (2.4, (255, 255, 255))):
        d.polygon([(c, c - r * k), (c + r * k, c), (c, c + r * k), (c - r * k, c)], fill=(*col, 255))
    a = np.asarray(im.resize((32, 32), Image.BOX)).copy()
    solid = a[..., 3] > 110
    a[..., 3] = solid * 255
    return Image.fromarray(a, "RGBA")


# ---- totem ---------------------------------------------------------------------------------------------------

def totem(v):
    """The vanilla totem, pixel for pixel, with a frosty tint."""
    a = np.asarray(v.image("textures/item/totem_of_undying.png")).astype(float)
    a[..., :3] = a[..., :3] * 0.78 + np.array((176, 206, 255)) * 0.22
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
    anim = {"animation": {"frametime": 3, "interpolate": True}}
    out = {
        "textures/block/obsidian.png": obsidian(),
        "textures/block/crying_obsidian.png": crying_obsidian(),
        "textures/block/respawn_anchor_top.png": anchor_top(True),
        "textures/block/respawn_anchor_top.png.mcmeta": anim,
        "textures/block/respawn_anchor_top_off.png": anchor_top(False),
        "textures/block/respawn_anchor_bottom.png": obsidian(ANCHOR),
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
