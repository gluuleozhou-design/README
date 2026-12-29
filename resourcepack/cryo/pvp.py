"""The pieces that matter in a crystal fight, drawn from scratch."""
import json
import math

import numpy as np
from PIL import Image, ImageDraw

from .blocks import S, fluid, glow
from .palette import AZURE, CYAN, ICE, INDIGO, LAVENDER, NAVY, NIGHT, PERIWINKLE, SKY, VIOLET, mix

OBSIDIAN, OBSIDIAN_EDGE = (13, 12, 27), (66, 70, 142)
BLACK = (7, 6, 15)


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
    d.rectangle([0, 0, S - 1, S - 1], outline=OBSIDIAN_EDGE)
    bright = mix(OBSIDIAN_EDGE, SKY, 0.6)
    for x, y, sx, sy in ((0, 0, 1, 1), (S - 1, 0, -1, 1), (0, S - 1, 1, -1), (S - 1, S - 1, -1, -1)):
        d.line([(x, y), (x + 3 * sx, y)], fill=bright)
        d.line([(x, y), (x, y + 3 * sy)], fill=bright)
    return im


def crying_obsidian():
    im = obsidian()
    d = ImageDraw.Draw(im)
    for x, y, h in ((5, 4, 11), (11, 13, 14), (17, 3, 8), (22, 12, 12), (27, 5, 9), (6, 21, 7), (17, 20, 8)):
        d.rectangle([x, y, x + 1, y + h], fill=AZURE)
        d.rectangle([x, y + h - 2, x + 1, y + h], fill=CYAN)
    return im


# ---- respawn anchor ------------------------------------------------------------------------------------------

def anchor_side(charge):
    im, d = rgba((S, S), (25, 21, 49))
    vgrad(im, (0, 0, S - 1, 6), (112, 94, 196), (58, 48, 116))
    trim, plate = (84, 72, 146), (33, 28, 63)
    d.rectangle([10, 19, 21, 30], fill=plate)
    # Notch and band share one silhouette, drawn once as trim and once as light.
    def notch(grow):
        d.rectangle([0, 7, S - 1, 10 + grow], fill=trim)
        d.polygon([(6 - grow, 10), (25 + grow, 10), (19 + grow, 16 + grow), (12 - grow, 16 + grow)], fill=trim)
        for flip in (0, 1):
            xs = [0, 4 + grow, 4 + grow, 2 + grow, 2 + grow, 0]
            ys = [21 - grow, 21 - grow, 26, 26, S - 1, S - 1]
            d.polygon([((S - 1 - x) if flip else x, y) for x, y in zip(xs, ys)], fill=trim)

    notch(1)
    before = np.asarray(im).copy()
    marker = (255, 0, 255)
    trim = marker
    notch(0)
    a = np.asarray(im).copy()
    lit = (a[..., :3] == marker).all(-1)
    ramp = np.array([mix(LAVENDER, SKY, min(1, max(0, (y - 7) / 22))) for y in range(S)], dtype=float)
    ramp[7] = ICE
    fill = np.repeat(ramp[:, None], S, 1) if charge else np.full((S, S, 3), BLACK, float)
    before[lit, :3] = fill[lit].round()
    im = Image.fromarray(before, "RGBA")
    d = ImageDraw.Draw(im)
    for i in range(4):  # one pip per charge
        x = 10 + (i % 2) * 7
        y = 20 + (i // 2) * 6
        d.rectangle([x, y, x + 4, y + 3], fill=mix(CYAN, ICE, 0.35) if i < charge else (16, 13, 33))
    return im


def anchor_frame(im):
    d = ImageDraw.Draw(im)
    for i, c in enumerate(((112, 94, 196), (92, 78, 168), (58, 48, 116), (30, 25, 58))):
        d.rectangle([i, i, S - 1 - i, S - 1 - i], outline=c)
    return im


def anchor_top():
    strip = fluid(S, 16, (74, 62, 186), (176, 206, 255))
    frames = [anchor_frame(strip.crop((0, i * S, S, i * S + S))) for i in range(16)]
    out = Image.new("RGBA", strip.size)
    for i, f in enumerate(frames):
        out.paste(f, (0, i * S))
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
    glass = wire_face(n, (255, 255, 255), (142, 160, 255), 5)
    core = wire_face(n, CYAN, VIOLET, 5)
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
        d.rectangle([x0 * U, y0 * U, (x0 + w) * U - 1, (y0 + h) * U - 1], fill=OBSIDIAN, outline=PERIWINKLE, width=3)
    return im


def crystal_icon():
    """Inventory icon: the same wire cube seen corner-on, with the glowing gem inside."""
    k = 8
    im, d = rgba((32 * k, 32 * k))
    c = 15.5 * k + k / 2
    hexagon = [(c + 14.2 * k * math.cos(math.radians(a)), c + 14.2 * k * math.sin(math.radians(a)))
               for a in range(-90, 270, 60)]
    for i in (0, 2, 4):
        d.line([(c, c), hexagon[i]], fill=(*PERIWINKLE, 255), width=int(1.5 * k))
    d.line(hexagon + hexagon[:2], fill=(255, 255, 255, 255), width=int(2.2 * k), joint="curve")
    for r, col in ((7.6, VIOLET), (6.2, AZURE), (4.4, CYAN), (2.4, (255, 255, 255))):
        d.polygon([(c, c - r * k), (c + r * k, c), (c, c + r * k), (c - r * k, c)], fill=(*col, 255))
    a = np.asarray(im.resize((32, 32), Image.BOX)).copy()
    solid = a[..., 3] > 110
    a[..., 3] = solid * 255
    return Image.fromarray(a, "RGBA")


# ---- totem ---------------------------------------------------------------------------------------------------

TOTEM = """
................
....oooooooo....
...oLLLLGGGGo...
...oLLGGGGGSo...
...oLCCGGCCSo...
...oGCEGGCESo...
...oGGGSSGGSo...
...ooGGGGGSoo...
.ooooLGGGGSoooo.
.oLLGLGCCGSGGSo.
.ooGGLGCEGSGSoo.
...ooLGGGGSoo...
....oLGGGSSo....
....ooGGSSoo....
.....oooooo.....
................
"""


def totem():
    key = {"o": (70, 50, 110), "L": (255, 240, 190), "G": (255, 208, 112), "S": (240, 160, 92), "C": CYAN, "E": AZURE}
    im, _ = rgba((16, 16))
    for y, row in enumerate(TOTEM.strip().splitlines()):
        for x, ch in enumerate(row):
            if ch != ".":
                im.putpixel((x, y), (*key[ch], 255))
    return im


# ---- fire ----------------------------------------------------------------------------------------------------

def low_fire(tip, mid, base, frames=8, height=8):
    a = np.zeros((S * frames, S, 4), "uint8")
    x = np.arange(S) * 2 * math.pi / S
    for f in range(frames):
        t = 2 * math.pi * f / frames
        top = 0.55 + 0.25 * np.sin(3 * x + t) + 0.2 * np.sin(5 * x - 2 * t)
        hs = np.clip((top * height).round(), 2, height).astype(int)
        for col, h in enumerate(hs):
            for i in range(h):
                k = i / max(1, h - 1)
                c = mix(base, mid, k * 2) if k < 0.5 else mix(mid, tip, k * 2 - 1)
                a[f * S + S - 1 - i, col] = (*c, 255)
    return Image.fromarray(a, "RGBA")


def build(v):
    blank = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    anim = {"animation": {"frametime": 2, "interpolate": True}}
    out = {
        "textures/block/obsidian.png": obsidian(),
        "textures/block/crying_obsidian.png": crying_obsidian(),
        "textures/block/glowstone.png": glow(mix(LAVENDER, ICE, 0.25)),
        "textures/block/respawn_anchor_top.png": anchor_top(),
        "textures/block/respawn_anchor_top.png.mcmeta": anim,
        "textures/block/respawn_anchor_top_off.png": anchor_frame(rgba((S, S), BLACK)[0]),
        "textures/block/respawn_anchor_bottom.png": anchor_frame(rgba((S, S), NAVY)[0]),
        "textures/entity/end_crystal/end_crystal.png": crystal(),
        "textures/item/end_crystal.png": crystal_icon(),
        "textures/item/totem_of_undying.png": totem(),
        "textures/block/fire_0.png": low_fire(VIOLET, (236, 150, 255), (255, 255, 255)),
        "textures/block/fire_0.png.mcmeta": {"animation": {"frametime": 2}},
        "textures/block/fire_1.png": blank,  # this sprite is the on-screen fire
        "textures/block/soul_fire_0.png": low_fire(AZURE, CYAN, (255, 255, 255)),
        "textures/block/soul_fire_0.png.mcmeta": {"animation": {"frametime": 2}},
        "textures/block/soul_fire_1.png": low_fire(AZURE, CYAN, (255, 255, 255)),
        "textures/block/soul_fire_1.png.mcmeta": {"animation": {"frametime": 2}},
    }
    for i in range(5):
        out[f"textures/block/respawn_anchor_side{i}.png"] = anchor_side(i)
    # Fire blocks used both sprites; point them all at the visible one.
    for n in v.names("models/block/"):
        text = v.read(n).decode()
        if "block/fire_1" in text:
            out[n] = json.loads(text.replace("block/fire_1", "block/fire_0"))
    return out
