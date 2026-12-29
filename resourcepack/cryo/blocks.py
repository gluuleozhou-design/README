"""World blocks: flat colors, one quiet pixel line per block, no noise."""
import copy
import math
from fnmatch import fnmatch

import numpy as np
from PIL import Image, ImageDraw

from .palette import (AZURE, CORAL, CYAN, ICE, LAVENDER, NIGHT, PERIWINKLE, VIOLET, clean, lightness, mix, shade,
                      tone)

S = 32

# Colors picked by hand; everything else is derived from the block's own average color.
HERO = {
    "grass_block_top": (168, 188, 255), "dirt": (156, 146, 220), "stone": (142, 156, 246),
    "deepslate": (92, 104, 178), "deepslate_top": (92, 104, 178), "sand": (217, 209, 255), "snow": (236, 242, 255),
    "end_stone": (206, 226, 255), "netherrack": (128, 104, 186), "bedrock": (74, 76, 128),
    "moss_block": (134, 186, 250), "pale_moss_block": (196, 206, 250), "cobblestone": (130, 143, 230),
    "powder_snow": (228, 236, 255), "gravel": (150, 152, 214), "clay": (168, 184, 246),
}
GRASS, DIRT = HERO["grass_block_top"], HERO["dirt"]

# First match wins: (pattern, drawing, color rule).
RULES = [
    ("*_ore", "ore", "tone"),
    ("*glazed*", None, None), ("*door*", None, None), ("*shulker_box", None, None), ("bamboo_fence*", None, None),
    ("cut_copper", "tile", "clean"), ("*_cut_copper", "tile", "clean"), ("copper_block", "flat", "clean"),
    ("exposed_copper", "flat", "clean"), ("weathered_copper", "flat", "clean"), ("oxidized_copper", "flat", "clean"),
    ("*_wool", "flat", "clean"), ("*_concrete", "flat", "clean"), ("*_concrete_powder", "flat", "clean"),
    ("*terracotta", "flat", "clean"), ("*coral_block", "flat", "clean"), ("*_froglight_*", "glow", "clean"),
    ("shroomlight", "glow", "clean"), ("raw_*_block", "tile", "clean"),
    ("diamond_block", "gem", "clean"), ("emerald_block", "gem", "clean"), ("gold_block", "gem", "clean"),
    ("iron_block", "gem", "clean"), ("lapis_block", "gem", "clean"), ("redstone_block", "gem", "clean"),
    ("coal_block", "gem", "tone"), ("netherite_block", "gem", "tone"), ("amethyst_block", "tile", "clean"),
    ("resin_block", "flat", "clean"), ("resin_bricks", "brick", "clean"), ("bricks", "brick", "clean"),
    ("red_mushroom_block", "flat", "clean"),
    ("stripped_*_top", "ring", "tone"), ("*_log_top", "ring", "tone"), ("*_stem_top", "ring", "tone"),
    ("stripped_*", "bark", "tone"), ("*_log", "bark", "tone"), ("mushroom_stem", "flat", "tone"),
    ("bamboo_mosaic", "tile", "tone"), ("*_planks", "plank", "tone"),
    ("chiseled_bookshelf*", None, None), ("*copper*", None, None),
    ("chiseled_*", "inset", "tone"), ("*mossy_stone_bricks", "brick", "tone"),
    ("*_bricks", "brick", "tone"), ("deepslate_tiles", "tile", "tone"), ("cracked_deepslate_tiles", "tile", "tone"),
    ("polished_*_top", "flat", "tone"), ("polished_basalt_side", "bark", "tone"), ("polished_*", "inset", "tone"),
    ("*cobble*", "cobble", "tone"), ("cut_*sandstone", "tile", "tone"), ("*sandstone", "band", "tone"),
    ("*sandstone_*", "flat", "tone"), ("basalt_side", "bark", "tone"), ("quartz_pillar", "bark", "tone"),
    ("purpur_pillar", "bark", "tone"), ("bone_block_side", "bark", "tone"), ("dark_prismarine", "tile", "tone"),
    ("purpur_block", "tile", "tone"), ("smooth_stone_slab_side", "band", "tone"), ("smooth_stone", "inset", "tone"),
] + [(n, "flat", "tone") for n in (
    "stone granite diorite andesite dirt coarse_dirt rooted_dirt packed_mud mud clay gravel suspicious_* sand red_sand "
    "snow powder_snow blue_ice packed_ice calcite tuff dripstone_block netherrack soul_sand soul_soil end_stone "
    "deepslate deepslate_top basalt_top smooth_basalt blackstone blackstone_top moss_block pale_moss_block podzol_top "
    "mycelium_top dirt_path_top *_nylium farmland farmland_moist grass_block_top nether_wart_block warped_wart_block "
    "brown_mushroom_block mushroom_block_inside quartz_block_* quartz_pillar_top purpur_pillar_top bone_block_top "
    "bedrock"
).split()]

GEMS = {"diamond": CYAN, "emerald": (110, 240, 170), "gold": (255, 214, 110), "iron": (255, 214, 196),
        "lapis": (70, 110, 255), "redstone": (255, 92, 110), "coal": (44, 46, 82), "copper": (255, 164, 122),
        "quartz": ICE}


# ---- drawing -------------------------------------------------------------------------------------------------

def canvas(c, a=255):
    im = Image.new("RGBA", (S, S), (*c, a))
    return im, ImageDraw.Draw(im)


def edge(d, c, amount=0.028):
    """A single faint line on two sides: tiles into a clean one-pixel grid."""
    line = shade(c, amount if lightness(c) < 0.9 else -amount)
    d.line([(0, 0), (S - 1, 0)], fill=line)
    d.line([(0, 0), (0, S - 1)], fill=line)


def flat(c):
    im, d = canvas(c)
    edge(d, c)
    return im


def brick(c):
    im, d = canvas(c)
    m = shade(c, -0.055)
    for y in (0, 16):
        d.line([(0, y), (S - 1, y)], fill=m)
    d.line([(0, 0), (0, 15)], fill=m)
    d.line([(16, 16), (16, S - 1)], fill=m)
    return im


def tile(c):
    im, d = canvas(c)
    m = shade(c, -0.05)
    for p in (0, 16):
        d.line([(0, p), (S - 1, p)], fill=m)
        d.line([(p, 0), (p, S - 1)], fill=m)
    return im


def plank(c):
    im, d = canvas(c)
    m, alt = shade(c, -0.05), shade(c, 0.012)
    for i in range(4):
        if i % 2:
            d.rectangle([0, i * 8, S - 1, i * 8 + 7], fill=alt)
        d.line([(0, i * 8), (S - 1, i * 8)], fill=m)
    return im


def bark(c):
    im, d = canvas(c)
    m = shade(c, -0.035)
    for x in (0, 8, 16, 24):
        d.line([(x, 0), (x, S - 1)], fill=m)
    return im


def ring(c):
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, S - 1], outline=shade(c, -0.09), width=3)
    d.rounded_rectangle([9, 9, 22, 22], 3, outline=shade(c, -0.035), width=2)
    return im


def inset(c):
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, S - 1], outline=shade(c, 0.03))
    d.rectangle([4, 4, S - 5, S - 5], outline=shade(c, -0.035))
    return im


def band(c):
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, 6], fill=shade(c, 0.025))
    d.line([(0, 7), (S - 1, 7)], fill=shade(c, -0.05))
    return im


def cobble(c, gap=None):
    im, d = canvas(gap or shade(c, -0.05))
    for box in ((1, 1, 18, 14), (20, 1, 31, 14), (1, 16, 10, 31), (12, 16, 31, 31)):
        d.rounded_rectangle(box, 3, fill=c)
    return im


def gem(c):
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, S - 1], outline=shade(c, -0.08), width=2)
    d.rectangle([2, 2, S - 3, S - 3], outline=shade(c, 0.07))
    d.polygon([(5, 5), (17, 5), (5, 17)], fill=shade(c, 0.05))
    return im


def glow(c):
    """Light sources: bright center easing out to the block color."""
    y, x = np.mgrid[0:S, 0:S]
    t = np.clip(1 - np.maximum(abs(x - 15.5), abs(y - 15.5)) / 15.5, 0, 1)[..., None] ** 0.8
    a = np.array(shade(c, -0.02)) * (1 - t) + np.array(mix(c, (255, 255, 255), 0.7)) * t
    return Image.fromarray(np.dstack([a.round().astype("uint8"), np.full((S, S), 255, "uint8")]), "RGBA")


def ore(c, g):
    im = flat(c)
    d = ImageDraw.Draw(im)
    for x, y, r in ((10, 10, 5), (22, 16, 6), (10, 23, 4)):
        d.polygon([(x, y - r), (x + r, y), (x, y + r), (x - r, y)], fill=g)
        d.polygon([(x, y - r), (x, y), (x - r, y)], fill=mix(g, (255, 255, 255), 0.45))
    return im


DRAW = {"flat": flat, "brick": brick, "tile": tile, "plank": plank, "bark": bark, "ring": ring, "inset": inset,
        "band": band, "cobble": cobble, "gem": gem, "glow": glow}


def side(top, body, depth=7):
    """Ground block side: a clean cap of the top color."""
    im = flat(body)
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, S - 1, depth], fill=top)
    d.line([(0, depth + 1), (S - 1, depth + 1)], fill=shade(body, -0.05))
    return im


def blades(c, height=8, seed=3):
    """A low tuft along the bottom edge."""
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    rng = np.random.default_rng(seed)
    for x in range(3, S - 3, 4):
        h = int(rng.integers(height // 2, height))
        d.rectangle([x, S - h, x + 1, S - 1], fill=mix(c, ICE, 0.35))
        d.rectangle([x, S - max(1, h // 2), x + 1, S - 1], fill=c)
    return im


def leaf(c):
    im, d = canvas(c)
    for x, y in ((5, 5), (21, 3), (13, 13), (27, 15), (4, 21), (19, 23), (11, 28), (28, 27)):
        d.rectangle([x, y, x + 2, y + 2], fill=(0, 0, 0, 0))
    for x, y in ((9, 7), (23, 9), (3, 13), (17, 17), (9, 21), (25, 21)):
        d.rectangle([x, y, x + 3, y + 3], fill=shade(c, 0.04))
    return im


def glass(c, body=0):
    im = Image.new("RGBA", (S, S), (*c, body))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, S - 1, S - 1], outline=(*mix(c, ICE, 0.35), 255 if not body else 190))
    d.line([(5, 9), (9, 5)], fill=(*ICE, 255 if not body else 190))
    return im


def fluid(size, frames, lo, hi, scale=1):
    """Slow seamless swirl. Returns a vertical strip of animation frames."""
    y, x = np.mgrid[0:size, 0:size] * 2 * math.pi / size * scale
    out = []
    for f in range(frames):
        t = 2 * math.pi * f / frames
        n = (np.sin(x + t) + np.sin(y - t) + np.sin(x + y + t) + np.sin(x - y - t)) / 8 + 0.5
        n = np.clip((n - 0.3) / 0.45, 0, 1)[..., None]
        out.append(np.array(lo) * (1 - n) + np.array(hi) * n)
    a = np.concatenate(out).round().astype("uint8")
    return Image.fromarray(np.dstack([a, np.full(a.shape[:2], 255, "uint8")]), "RGBA")


# ---- assembling ----------------------------------------------------------------------------------------------

def average(im):
    a = np.asarray(im, dtype=float)
    w = a[..., 3:] / 255
    return tuple((a[..., :3] * w).sum((0, 1)) / max(w.sum(), 1e-6))


def untint(model):
    m = copy.deepcopy(model)
    for e in m.get("elements", []):
        for f in e.get("faces", {}).values():
            f.pop("tintindex", None)
    return m


def build(v):
    out = {}

    def put(name, im, meta=None):
        path = f"textures/block/{name}.png"
        if path in v.files:
            out[path] = im
            if meta:
                out[path + ".mcmeta"] = meta

    for path in v.names("textures/block/"):
        if not path.endswith(".png"):
            continue
        name = path[len("textures/block/"):-4]
        rule = next((r for r in RULES if fnmatch(name, r[0])), None)
        if not rule or not rule[1]:
            continue
        src = v.image(path)
        if src.width != 16 or src.getchannel("A").getextrema()[0] < 255:
            continue
        base = HERO.get(name) or (tone if rule[2] == "tone" else clean)(average(src))
        if name.startswith("suspicious_"):
            base = HERO["sand" if "sand" in name else "gravel"]
            put(name, inset(base))
        elif rule[1] == "ore":
            host = "deepslate" if name.startswith("deepslate") else "netherrack" if name.startswith("nether") else "stone"
            put(name, ore(HERO[host], next(c for g, c in GEMS.items() if g in name)))
        else:
            put(name, DRAW[rule[1]](base))

    # Ground sides
    put("grass_block_side", side(GRASS, DIRT))
    put("grass_block_side_overlay", Image.new("RGBA", (S, S), (0, 0, 0, 0)))
    put("grass_block_snow", side(HERO["snow"], DIRT))
    for n in ("podzol", "mycelium", "dirt_path"):
        top = out.get(f"textures/block/{n}_top.png")
        if top:
            put(f"{n}_side", side(top.getpixel((16, 16))[:3], DIRT, 5))
    for n in ("crimson", "warped"):
        top = out[f"textures/block/{n}_nylium.png"].getpixel((16, 16))[:3]
        put(f"{n}_nylium_side", side(top, HERO["netherrack"]))

    # Plants and leaves: nothing tall, nothing a biome can recolor
    leaves = {"oak": (134, 178, 250), "birch": (168, 208, 255), "spruce": (104, 136, 224), "jungle": (124, 184, 255),
              "acacia": (150, 176, 250), "dark_oak": (106, 130, 222), "mangrove": (128, 160, 244),
              "pale_oak": (200, 204, 246), "azalea": (150, 196, 255), "flowering_azalea": (196, 176, 255),
              "cherry": (222, 190, 255)}
    for n, c in leaves.items():
        put(f"{n}_leaves", leaf(c))
    tuft = shade(GRASS, -0.05)
    put("short_grass", blades(tuft))
    put("fern", blades(shade(tuft, -0.03), seed=5))
    for n in ("tall_grass", "large_fern"):
        put(f"{n}_bottom", blades(tuft, 9, seed=7))
        put(f"{n}_top", Image.new("RGBA", (S, S), (0, 0, 0, 0)))
    out["models/block/grass_block.json"] = untint(v.json("models/block/grass_block.json"))
    out["models/block/leaves.json"] = untint(v.json("models/block/leaves.json"))
    for n in ("short_grass", "fern", "tall_grass_bottom", "tall_grass_top", "large_fern_bottom", "large_fern_top"):
        out[f"models/block/{n}.json"] = {"parent": "minecraft:block/cross",
                                         "textures": {"cross": f"minecraft:block/{n}"}}
    for n in v.names("textures/colormap/"):
        out[n] = Image.new("RGBA", (256, 256), (*GRASS, 255))

    # The game rotates these at random, which would break the grid lines into a maze.
    for n in v.names("blockstates/"):
        if n[len("blockstates/"):-5] in ("lily_pad", "sea_pickle", "turtle_egg", "sculk"):
            continue
        state = v.json(n)
        if any(isinstance(m, list) for m in state.get("variants", {}).values()):
            state["variants"] = {k: m[0] if isinstance(m, list) else m for k, m in state["variants"].items()}
            out[n] = state

    # Glass, ice, lights, fluids
    put("glass", glass(PERIWINKLE))
    put("tinted_glass", glass(shade(VIOLET, -0.25), 150))
    put("ice", glass(AZURE, 140))
    for path in v.names("textures/block/"):
        if path.endswith("_stained_glass.png"):
            n = path[len("textures/block/"):-4]
            put(n, glass(clean(average(v.image(path))), 105))
    put("sea_lantern", glow(mix(CYAN, ICE, 0.3)))
    put("prismarine", cobble(tone((99, 156, 151))))
    put("magma", cobble(mix(CORAL, NIGHT, 0.72), CORAL))
    lava = (mix(CORAL, (255, 96, 110), 0.4), mix(CORAL, (255, 226, 190), 0.55))
    slow = {"animation": {"frametime": 4, "interpolate": True}}
    put("lava_still", fluid(16, 16, *lava), slow)
    put("lava_flow", fluid(32, 16, *lava, scale=2), slow)
    for n, size in (("water_still", 16), ("water_flow", 32)):
        im = fluid(size, 16, (196, 196, 204), (226, 226, 236), scale=size // 16)
        im.putalpha(150)
        put(n, im, slow)
    put("water_overlay", Image.new("RGBA", (16, 16), (210, 210, 220, 130)))
    return out
