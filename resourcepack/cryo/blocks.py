"""World blocks: each keeps its own color with a little frost, drawn flat with one quiet line and no noise."""
import math
from fnmatch import fnmatch

import numpy as np
from PIL import Image, ImageDraw

from .palette import AMOUNT, AZURE, CYAN, FROST, ICE, STRONG, PERIWINKLE, frost, lightness, mix, shade

S = 32

# First match wins: (pattern, drawing). None leaves the vanilla texture alone.
RULES = [
    ("*_ore", "ore"),
    ("*glazed*", None), ("*door*", None), ("*shulker_box", None), ("bamboo_fence*", None),
    ("cut_copper", "tile"), ("*_cut_copper", "tile"), ("copper_block", "flat"),
    ("exposed_copper", "flat"), ("weathered_copper", "flat"), ("oxidized_copper", "flat"),
    ("*_wool", "flat"), ("*_concrete", "flat"), ("*_concrete_powder", "flat"),
    ("*terracotta", "flat"), ("*coral_block", "flat"), ("*_froglight_*", "glow"),
    ("shroomlight", "glow"), ("raw_*_block", "tile"),
    ("diamond_block", "gem"), ("emerald_block", "gem"), ("gold_block", "gem"),
    ("iron_block", "gem"), ("lapis_block", "gem"), ("redstone_block", "gem"),
    ("coal_block", "gem"), ("netherite_block", "gem"), ("amethyst_block", "tile"),
    ("resin_block", "flat"), ("resin_bricks", "brick"), ("bricks", "brick"),
    ("red_mushroom_block", "flat"), ("glowstone", "glow"), ("sea_lantern", "glow"),
    ("stripped_*_top", "ring"), ("*_log_top", "ring"), ("*_stem_top", "ring"),
    ("stripped_*", "bark"), ("*_log", "bark"), ("mushroom_stem", "flat"),
    ("bamboo_mosaic", "tile"), ("*_planks", "plank"),
    ("chiseled_bookshelf*", None), ("*copper*", None),
    ("chiseled_*", "inset"), ("*mossy_stone_bricks", "brick"),
    ("*_bricks", "brick"), ("deepslate_tiles", "tile"), ("cracked_deepslate_tiles", "tile"),
    ("polished_*_top", "flat"), ("polished_basalt_side", "bark"), ("polished_*", "inset"),
    ("*cobble*", "cobble"), ("cut_*sandstone", "tile"), ("*sandstone", "band"),
    ("*sandstone_*", "flat"), ("basalt_side", "bark"), ("quartz_pillar", "bark"),
    ("purpur_pillar", "bark"), ("bone_block_side", "bark"), ("dark_prismarine", "tile"),
    ("purpur_block", "tile"), ("smooth_stone_slab_side", "band"), ("smooth_stone", "inset"),
] + [(n, "flat") for n in (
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


# These carry a bit more blue than the rest. Deepslate is here so that its ores match it. Grass gets its extra blue
# through the biome color map further down.
BLUER = {"stone", "cobblestone", "mossy_cobblestone", "deepslate", "deepslate_top", "cobbled_deepslate"}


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
    a = np.array(shade(c, -0.02)) * (1 - t) + np.array(mix(shade(c, 0.12), (255, 255, 255), 0.45)) * t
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


def build(v):
    out = {}

    def own(name):
        """The block's own average color, frosted. Glowstone averages to brown, so it gets its bright tone."""
        if name == "glowstone":
            return frost((244, 188, 104), 0.1)
        return frost(average(v.image(f"textures/block/{name}.png")), STRONG if name in BLUER else AMOUNT)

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
        base = own(name)
        if name.startswith("suspicious_"):
            put(name, inset(own("sand" if "sand" in name else "gravel")))
        elif rule[1] == "ore":
            host = "deepslate" if name.startswith("deepslate") else "netherrack" if name.startswith("nether") else "stone"
            put(name, ore(own(host), frost(next(c for g, c in GEMS.items() if g in name), 0.12)))
        else:
            put(name, DRAW[rule[1]](base))

    # Ground sides. The grass cap is a gray overlay that the game colors by biome, like the top.
    dirt, grass = own("dirt"), shade(own("grass_block_top"), 0.06)
    put("grass_block_top", flat(grass))
    put("grass_block_side", flat(dirt))
    overlay = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    overlay.paste((*grass, 255), (0, 0, S, 8))
    put("grass_block_side_overlay", overlay)
    put("grass_block_snow", side(own("snow"), dirt))
    for n in ("podzol", "mycelium", "dirt_path"):
        put(f"{n}_side", side(own(f"{n}_top"), dirt, 5))
    for n in ("crimson", "warped"):
        put(f"{n}_nylium_side", side(own(f"{n}_nylium"), own("netherrack")))

    # Plants and leaves: nothing tall
    for path in v.names("textures/block/"):
        if path.endswith("_leaves.png"):
            n = path[len("textures/block/"):-4]
            put(n, leaf(own(n)))
    for i, n in enumerate(("short_grass", "fern", "tall_grass_bottom", "large_fern_bottom")):
        put(n, blades(own(n), seed=3 + i))
    for n in ("tall_grass_top", "large_fern_top"):
        put(n, Image.new("RGBA", (S, S), (0, 0, 0, 0)))
    for n in v.names("textures/colormap/"):
        amount = STRONG if n.endswith("/grass.png") else AMOUNT
        out[n] = Image.blend(v.image(n), Image.new("RGBA", (256, 256), (*FROST, 255)), amount)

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
    put("tinted_glass", glass(own("tinted_glass"), 150))
    put("ice", glass(own("ice"), 150))
    for path in v.names("textures/block/"):
        if path.endswith("_stained_glass.png"):
            n = path[len("textures/block/"):-4]
            put(n, glass(own(n), 105))
    put("prismarine", cobble(own("prismarine")))
    put("magma", cobble(frost((62, 32, 30)), frost((255, 138, 48))))
    lava = frost((222, 92, 24), 0.06), frost((255, 172, 70), 0.06)
    slow = {"animation": {"frametime": 4, "interpolate": True}}
    put("lava_still", fluid(16, 16, *lava), slow)
    put("lava_flow", fluid(32, 16, *lava, scale=2), slow)
    for n, size in (("water_still", 16), ("water_flow", 32)):
        im = fluid(size, 16, (196, 196, 204), (226, 226, 236), scale=size // 16)
        im.putalpha(150)
        put(n, im, slow)
    put("water_overlay", Image.new("RGBA", (16, 16), (210, 210, 220, 130)))
    return out
