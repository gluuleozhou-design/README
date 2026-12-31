"""The lavender version is the ice version with its blue turned lavender and a purple tint over the world."""
import io

import numpy as np
import pytest
from PIL import Image

from cryo import blocks, pack
from cryo.palette import lab
from cryo.themes import ICE, LAVENDER

PVP = ("block/respawn_anchor_side0", "block/respawn_anchor_side1", "block/respawn_anchor_top", "block/respawn_anchor_bottom",
       "block/fire_0", "block/glowstone", "item/end_crystal", "item/totem_of_undying", "entity/end_crystal/end_crystal")


@pytest.fixture(scope="module")
def both(v):
    return pack.contents(v.version, ICE), pack.contents(v.version, LAVENDER)


def tex(files, n):
    return np.asarray(files[f"assets/minecraft/textures/{n}.png"].convert("RGBA")).astype(int)


def colors(a):
    a = a.reshape(-1, 4)
    return lab(a[a[:, 3] > 0][:, :3])


def test_same_files_and_only_images_and_the_screen_tint_differ(both):
    ice, lav = both
    assert not set(ice) - set(lav)
    assert all(n.startswith("assets/minecraft/items/") for n in set(lav) - set(ice))  # leaf icons
    other = {n for n in ice if not isinstance(ice[n], Image.Image) and ice[n] != lav[n]}
    assert other == {"assets/minecraft/shaders/core/lightmap.fsh", "pack.mcmeta"}


def test_same_shapes_and_brightness(both):
    ice, lav = both
    for n in ice:
        if isinstance(ice[n], Image.Image) and n.startswith("assets/minecraft/textures/"):
            a, b = (np.asarray(x[n].convert("RGBA")) for x in both)
            assert a.shape == b.shape and (a[..., 3] == b[..., 3]).all(), n
    for n in PVP:
        a, b = (colors(tex(x, n)) for x in both)
        assert np.abs(a[:, 0] - b[:, 0]).max() < 0.05, n


def test_no_blue_is_left_on_the_pvp_pieces(both):
    for n in PVP:
        c = colors(tex(both[1], n))
        hue, chroma = np.degrees(np.arctan2(c[:, 2], c[:, 1])) % 360, np.hypot(c[:, 1], c[:, 2])
        strong = chroma > 0.03
        green = (hue > 120) & (hue < 190)  # the totem's eyes
        assert strong.any(), n
        assert ((hue > 288) & (hue < 318) | green)[strong].all(), n
        assert green[strong].any() == (n == "item/totem_of_undying")


def test_real_block_colors_stay(both):
    """Blue wool is still blue wool, and a diamond is still a diamond."""
    for n in ("blue_wool", "light_blue_concrete", "diamond_block", "lapis_block", "red_wool", "red_concrete", "gold_block",
              "blue_ice"):
        a, b = (colors(tex(x, f"block/{n}")).mean(0) for x in both)
        assert np.abs(a - b).max() < 0.02, n


def test_the_world_is_clearly_purple(both):
    """Asked for: a stronger purple tint on blocks. Grays carry it most, and dirt, wood and sand lean to it as well."""
    toward = np.array(LAVENDER.accent)
    for n, least in (("stone", 0.045), ("cobblestone", 0.045), ("deepslate", 0.04), ("andesite", 0.03), ("gravel", 0.025),
                     ("dirt", 0.018), ("oak_planks", 0.018), ("sand", 0.018), ("bricks", 0.018)):
        a, b = (colors(tex(x, f"block/{n}")).mean(0) for x in both)
        assert (b[1:] - a[1:]) @ toward > least, n


def on_screen(files, texture, fixed=None, at=(50, 173), colormap="grass"):
    """A gray plant texture times its biome color, or times the green in the game's code."""
    t = tex(files, f"block/{texture}").reshape(-1, 4).astype(float)
    tint = np.array(fixed) if fixed else tex(files, f"colormap/{colormap}")[at[1], at[0], :3]
    return lab((t[t[:, 3] > 0][:, :3] * tint / 255).mean(0)[None])[0]


def test_grass_and_leaves_are_purple_in_every_biome(both):
    looks = [on_screen(both[1], "grass_block_top", at=p) for p in ((50, 173), (76, 112), (191, 203), (0, 255))]
    looks += [on_screen(both[1], "oak_leaves", at=(50, 173), colormap="foliage")]
    looks += [on_screen(both[1], n, fixed=c) for n, c in blocks.FIXED.items()]
    for x in looks:
        assert np.hypot(*x[1:]) > 0.05 and 285 < np.degrees(np.arctan2(x[2], x[1])) % 360 < 335, x
    stone = colors(tex(both[1], "block/stone")).mean(0)
    assert np.hypot(*(looks[0] - stone)[1:]) > 0.02  # the ground is not one purple mush
    ice = on_screen(both[0], "grass_block_top")
    assert ice[1] < -0.04  # still green there


def test_leaf_icons_match_the_trees(both):
    names = {n.split("/")[-1][:-5] for n in set(both[1]) - set(both[0])}
    assert {"oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "vine"} == names
    for n in names:
        value = both[1][f"assets/minecraft/items/{n}.json"]["model"]["tints"][0]["value"]
        r, g, b = (value >> s & 255 for s in (16, 8, 0))
        assert -(1 << 24) <= value < 0 and g < r < b, n


def test_stone_leans_lavender_with_clear_lines(both):
    for n in ("stone", "deepslate", "andesite"):
        r, g, b = tex(both[1], f"block/{n}")[..., :3].reshape(-1, 3).mean(0)
        assert g < r < b and g + 12 < b < g + 50, n
    lines = colors(tex(both[1], "block/stone_bricks"))
    top = lines[np.hypot(lines[:, 1], lines[:, 2]).argmax()]
    assert np.hypot(*top[1:]) > 0.045 and top[1] > 0


def test_charged_anchor_does_not_look_like_crying_obsidian(both):
    """Both are purple now. You can only place crystals on one of them."""
    anchor, crying = (tex(both[1], n) for n in ("block/respawn_anchor_side1", "block/crying_obsidian"))
    assert colors(anchor[2])[:, 0].min() > colors(crying)[:, 0].max() + 0.1  # its band is brighter than any of the tears


def test_building_one_does_not_leak_into_the_other(v, both):
    again = pack.contents(v.version)
    n = "assets/minecraft/textures/block/stone_bricks.png"
    assert (np.asarray(again[n]) == np.asarray(both[0][n])).all()


def test_zip_names(tmp_path):
    assert pack.filename("1.21.4", ICE) == "Cryo-1.21.4.zip"
    assert pack.filename("1.21.4", LAVENDER) == "Cryo-Lavender-1.21.4.zip"
