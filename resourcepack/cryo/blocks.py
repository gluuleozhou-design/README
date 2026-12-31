"""Every block in the game. Common ones are drawn flat with one quiet line; the rest are simplified vanilla textures."""
import math
from fnmatch import fnmatch

import numpy as np
from PIL import Image, ImageDraw

from .clean import simplify_file
from .palette import COOL, COOLER, ICE, PERIWINKLE, from_lab, grade, groove, lab, lightness, mix, shade, theme, turn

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
    ("stripped_*", "bark"), ("*_log", "bark"),
    ("furnace_side", "casing"), ("furnace_top", "casing"), ("smoker_bottom", "casing"), ("blast_furnace_top", "casing"),
    ("piston_bottom", "inset"), ("barrel_top", "lid"), ("barrel_bottom", "lid"), ("barrel_side", "staves"),
    ("hay_block_side", "straw"), ("hay_block_top", "ring"), ("jukebox_side", "inset"), ("note_block", "note"),
    ("smithing_table_bottom", "plank"), ("crafter_bottom", "inset"), ("mushroom_stem", "flat"),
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

GEMS = {"diamond": (64, 224, 250), "emerald": (24, 214, 112), "gold": (255, 204, 48), "iron": (236, 184, 152),
        "lapis": (42, 88, 238), "redstone": (242, 32, 48), "coal": (36, 38, 56), "copper": (242, 122, 74),
        "quartz": (240, 234, 228)}

# These carry a bit more blue than the other grays. Deepslate is here so that its ores match it.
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
    m = groove(c, 0.055)
    for y in (0, 16):
        d.line([(0, y), (S - 1, y)], fill=m)
    d.line([(0, 0), (0, 15)], fill=m)
    d.line([(16, 16), (16, S - 1)], fill=m)
    return im


def tile(c):
    im, d = canvas(c)
    m = groove(c, 0.05)
    for p in (0, 16):
        d.line([(0, p), (S - 1, p)], fill=m)
        d.line([(p, 0), (p, S - 1)], fill=m)
    return im


def plank(c):
    im, d = canvas(c)
    m, alt = groove(c, 0.05), shade(c, 0.012)
    for i in range(4):
        if i % 2:
            d.rectangle([0, i * 8, S - 1, i * 8 + 7], fill=alt)
        d.line([(0, i * 8), (S - 1, i * 8)], fill=m)
    return im


def bark(c):
    im, d = canvas(c)
    m = groove(c, 0.035)
    for x in (0, 8, 16, 24):
        d.line([(x, 0), (x, S - 1)], fill=m)
    return im


def ring(c):
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, S - 1], outline=shade(c, -0.09), width=3)
    d.rounded_rectangle([9, 9, 22, 22], 3, outline=groove(c, 0.035), width=2)
    return im


def inset(c):
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, S - 1], outline=shade(c, 0.03))
    d.rectangle([4, 4, S - 5, S - 5], outline=groove(c, 0.035))
    return im


def band(c):
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, 6], fill=shade(c, 0.025))
    d.line([(0, 7), (S - 1, 7)], fill=groove(c, 0.05))
    return im


def cobble(c, gap=None):
    im, d = canvas(gap or groove(c, 0.05))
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


def casing(c):
    """Machine side: a plain plate in a frame."""
    im, d = canvas(c)
    d.rectangle([0, 0, S - 1, S - 1], outline=shade(c, -0.09), width=2)
    d.rectangle([2, 2, S - 3, S - 3], outline=shade(c, 0.05))
    d.line([(3, 16), (S - 4, 16)], fill=groove(c, 0.06))
    return im


def lid(c):
    im = bark(shade(c, 0.03))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, S - 1, S - 1], outline=shade(c, -0.13), width=3)
    d.rectangle([3, 3, S - 4, S - 4], outline=groove(c, 0.05))
    return im


def staves(c):
    im = bark(shade(c, 0.02))
    d = ImageDraw.Draw(im)
    for y in (4, 24):
        d.rectangle([0, y, S - 1, y + 3], fill=(62, 58, 70))
        d.line([(0, y), (S - 1, y)], fill=(92, 90, 108))
    return im


def straw(c):
    im = bark(c)
    d = ImageDraw.Draw(im)
    for y in (6, 22):
        d.rectangle([0, y, S - 1, y + 3], fill=(178, 52, 34))
    return im


def comb(c):
    """Honeycomb: rows of rounded cells, every other row shifted by half a cell."""
    im, d = canvas((255, 196, 66))
    for row, y in enumerate((0, 8, 16, 24)):
        for x in range(-8 if row % 2 else 0, S, 16):
            d.polygon([(x + 1, y + 2), (x + 4, y), (x + 11, y), (x + 14, y + 2), (x + 14, y + 4), (x + 11, y + 6),
                       (x + 4, y + 6), (x + 1, y + 4)], fill=c)
    return im


def debris(c):
    im = band(c)
    d = ImageDraw.Draw(im)
    for x, y, w in ((3, 3, 9), (19, 3, 6), (8, 13, 12), (25, 14, 5), (2, 22, 6), (14, 23, 13)):
        d.rectangle([x, y, x + w, y + 3], fill=shade(c, 0.1))
        d.line([(x, y + 4), (x + w, y + 4)], fill=shade(c, -0.09))
    return im


def note(c):
    im = inset(c)
    d = ImageDraw.Draw(im)
    light = shade(c, 0.2)
    d.rectangle([12, 9, 21, 11], fill=light)
    for x in (12, 20):
        d.rectangle([x, 9, x + 1, 20], fill=light)
        d.rectangle([x - 3, 19, x + 1, 22], fill=light)
    return im


DRAW = {"casing": casing, "lid": lid, "staves": staves, "straw": straw, "note": note, "flat": flat, "brick": brick, "tile": tile, "plank": plank, "bark": bark, "ring": ring, "inset": inset,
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


def tinted(name):
    """Gray textures that the game colors by biome. They stay gray, or the biome color would shift."""
    return name in ("vine", "lily_pad", "sugar_cane", "bush", "leaf_litter", "pink_petals_stem", "wildflowers_stem",
                    "grass_block_top") or name.endswith(
        ("melon_stem", "pumpkin_stem", "_grass", "fern", "_grass_bottom", "_grass_top", "fern_bottom", "fern_top")
    ) or "redstone_dust" in name or name.endswith("_leaves") and not name.startswith(("cherry", "azalea", "flowering", "pale"))


def planted(x):
    """A plant green, in Oklab, as the theme wants it. Ice leaves it alone; lavender turns it purple.

    Purple mixed into green only makes gray, so most of the green has to go."""
    hue, amount, stays, lift = theme().grass
    side = np.array((math.cos(math.radians(hue)), math.sin(math.radians(hue))))
    return np.concatenate([x[..., :1] + lift, x[..., 1:] * stays + amount * side], -1)


def fresh(colormap, turn):
    """Biome greens turned a little toward blue-green and made richer."""
    a = np.asarray(colormap.convert("RGBA"))
    x = lab(a[..., :3])
    c, s = math.cos(math.radians(turn)), math.sin(math.radians(turn))
    x[..., 1:] = x[..., 1:] @ np.array(((c, s), (-s, c))) * 1.06
    return Image.fromarray(np.dstack([from_lab(planted(x)).round().astype("uint8"), a[..., 3]]), "RGBA")


# Leaves that are one green in every biome. That green is in the game's code, so only the texture can change it.
FIXED = {"spruce_leaves": (97, 153, 97), "birch_leaves": (128, 167, 85)}


def refit(name, gray):
    """The texture color that comes out as the theme's leaf color after the game multiplies its fixed green in."""
    if theme().grass[1] == 0 or name not in FIXED:
        return gray
    green = np.array(FIXED[name], float)
    want = np.array(gray) * from_lab(planted(lab(green))) / green
    return tuple(int(c) for c in (want * min(1, 235 / want.max())).round())  # darker, where there is not enough blue in it


def leaf_icons(v):
    """Leaves in the inventory do not use the biome colors, they have a green of their own."""
    if theme().grass[1] == 0:
        return {}
    out = {}
    for n in v.names("items/"):
        name = n[len("items/"):-5]
        if (name.endswith("_leaves") or name == "vine") and name not in FIXED:
            item = v.json(n)
            for t in item["model"].get("tints", ()):
                if t["type"] == "minecraft:constant":
                    rgb = [t["value"] >> s & 255 for s in (16, 8, 0)]
                    r, g, b = (int(c) for c in from_lab(planted(lab(np.array(rgb, float)))).round())
                    t["value"] = (r << 16 | g << 8 | b) - (1 << 24)
                    out[n] = item
    return out


# Drawn in pvp.py
ELSEWHERE = {"obsidian", "crying_obsidian", "fire_0", "fire_1", "soul_fire_0", "soul_fire_1", "respawn_anchor_bottom",
             "respawn_anchor_top", "respawn_anchor_top_off", *(f"respawn_anchor_side{i}" for i in range(5))}
# Blocks the game draws like creatures, with textures of their own
MODELED = ("chest/", "bed/", "shulker/", "signs/", "decorated_pot/", "bell/", "conduit/", "enchanting_table_book")


def the_rest(v, out):
    """Simplified vanilla for every block not drawn above, plus the icons of blocks that have one."""
    for path in v.names("textures/"):
        if not path.endswith(".png") or path in out:
            continue
        folder, name = path[len("textures/"):-4].split("/", 1)
        if folder == "block":
            wanted = name not in ELSEWHERE and not name.startswith("destroy_stage")
        elif folder == "entity":
            wanted = name.startswith(MODELED)
        else:
            wanted = folder == "item" and f"blockstates/{name}.json" in v.files and name not in (
                "barrier", "light", "structure_void")
        if wanted:
            fine = "door" in name or "pottery" in name  # panels on pale doors are barely darker than the door
            out[path] = simplify_file(v.read(path), theme().name, 9 if folder == "entity" else 6,
                                      *((0.022, 0.3) if fine else (0.05, 1)), 0 if tinted(name) else COOL)
            if path + ".mcmeta" in v.files:
                out[path + ".mcmeta"] = v.read(path + ".mcmeta")


def build(v):
    out = {}

    def own(name):
        """The block's own average color, graded. Glowstone is the exception: it glows blue."""
        if name == "glowstone":
            return turn((132, 180, 250))
        return grade(average(v.image(f"textures/block/{name}.png")), COOLER if name in BLUER else 0 if tinted(name) else COOL)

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
            put(name, ore(own(host), next(c for g, c in GEMS.items() if g in name)))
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
            put(n, leaf(refit(n, own(n))))
    for i, n in enumerate(("short_grass", "fern", "tall_grass_bottom", "large_fern_bottom")):
        put(n, blades(own(n), seed=3 + i))
    for n in ("tall_grass_top", "large_fern_top"):
        put(n, Image.new("RGBA", (S, S), (0, 0, 0, 0)))
    for n in v.names("textures/colormap/"):
        out[n] = fresh(v.image(n), 11 if n.endswith("/grass.png") else 6)
    out |= leaf_icons(v)

    # The game rotates these at random, which would break the grid lines into a maze.
    for n in v.names("blockstates/"):
        if n[len("blockstates/"):-5] in ("lily_pad", "sea_pickle", "turtle_egg", "sculk"):
            continue
        state = v.json(n)
        if any(isinstance(m, list) for m in state.get("variants", {}).values()):
            state["variants"] = {k: m[0] if isinstance(m, list) else m for k, m in state["variants"].items()}
            out[n] = state

    # Glass, ice, lights, fluids
    put("glass", glass(turn(PERIWINKLE)))
    put("tinted_glass", glass(own("tinted_glass"), 150))
    put("ice", glass(own("ice"), 150))
    for path in v.names("textures/block/"):
        if path.endswith("_stained_glass.png"):
            n = path[len("textures/block/"):-4]
            put(n, glass(own(n), 105))
    for n, base, vein in (("crimson_stem", (92, 25, 30), (164, 32, 34)), ("warped_stem", (56, 52, 78), (24, 152, 146))):
        im = bark(base)
        d = ImageDraw.Draw(im)
        for x, y0, y1 in ((3, 2, 13), (12, 12, 27), (20, 0, 9), (20, 24, 31), (28, 8, 22)):
            d.line([(x, y0), (x, y1)], fill=vein, width=2)
        put(n, im)
    put("honeycomb_block", comb((226, 134, 14)))
    put("ancient_debris_side", debris((96, 58, 49)))
    im = ring((96, 58, 49))
    d = ImageDraw.Draw(im)
    d.rectangle([4, 4, S - 5, S - 5], outline=(150, 132, 124), width=2)
    d.rectangle([13, 13, 18, 18], fill=(150, 132, 124))
    put("ancient_debris_top", im)
    im, d = canvas((62, 206, 198))
    d.rectangle([4, 4, S - 5, S - 5], fill=(116, 230, 224))
    d.rectangle([9, 9, S - 10, S - 10], fill=(206, 252, 250))
    put("beacon", im)
    put("prismarine", cobble(own("prismarine")))
    put("magma", cobble((66, 28, 26), (255, 138, 40)))
    lava = (226, 88, 18), (255, 172, 62)
    slow = {"animation": {"frametime": 4, "interpolate": True}}
    put("lava_still", fluid(16, 16, *lava), slow)
    put("lava_flow", fluid(32, 16, *lava, scale=2), slow)
    for n, size in (("water_still", 16), ("water_flow", 32)):
        im = fluid(size, 16, (196, 196, 204), (226, 226, 236), scale=size // 16)
        im.putalpha(150)
        put(n, im, slow)
    put("water_overlay", Image.new("RGBA", (16, 16), (210, 210, 220, 130)))
    the_rest(v, out)
    return out
