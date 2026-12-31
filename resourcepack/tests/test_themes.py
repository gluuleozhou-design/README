"""The lavender version is the ice version with its blue turned lavender and its world softened to purplish white."""
import io

import numpy as np
import pytest
from PIL import Image

from cryo import pack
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
    assert all("/models/block/" in n or n.endswith("/items/vine.json") for n in set(lav) - set(ice))  # ground colors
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


def test_the_world_is_purplish_white_not_purple(both):
    """The user found a strong purple tint far too purple. Blocks lean to a pale, soft lavender white instead."""
    for n in ("stone", "cobblestone", "andesite", "gravel", "stone_bricks", "white_wool", "snow", "grass_block_top"):
        L, a, b = colors(tex(both[1], f"block/{n}")).mean(0)
        assert L > 0.62 and 0.008 < np.hypot(a, b) < 0.05, n
        assert 275 < np.degrees(np.arctan2(b, a)) % 360 < 335, n
    for n in ("dirt", "oak_planks", "spruce_planks", "sand", "bricks"):  # paler, but still warm
        a, b = (colors(tex(x, f"block/{n}")).mean(0) for x in both)
        assert b[0] > a[0] + 0.02 and np.hypot(*b[1:]) > 0.03 and b[2] > 0, n


def test_easy_to_look_at(both):
    """Bright ground glares and hides the white lines of a crystal. Dark blocks stay dark, so they stand out on it."""
    L = lambda n: colors(tex(both[1], f"block/{n}"))[:, 0].mean()
    assert 0.7 < L("grass_block_top") < 0.79
    assert L("stone") < L("grass_block_top") - 0.04 and L("oak_leaves") < L("grass_block_top") - 0.04
    for n in ("obsidian", "coal_block", "black_concrete", "respawn_anchor_side0"):
        assert L(n) < 0.35, n


def test_grass_and_leaves_have_one_color_in_every_biome(v, both):
    """The game multiplies a biome green into any face with a tint index. Some of those greens are in its code."""
    models = {n: m for n, m in both[1].items() if n not in both[0] and "/models/block/" in n}
    leaves = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove"}
    assert {n.split("/")[-1][:-5] for n in models} == {"grass_block", *(f"{x}_leaves" for x in leaves)}
    for m in models.values():
        parent = v.read(f"models/{m['parent'].removeprefix('minecraft:')}.json").decode()
        assert "tintindex" not in parent and "elements" not in m
    ice = tex(both[0], "colormap/grass")[173, 50]
    assert ice[1] > ice[0] and ice[1] > ice[2] + 40  # still green in the blue version
    for n in ("grass", "foliage"):  # short grass, ferns and vines
        r, g, b = tex(both[1], f"colormap/{n}")[173, 50, :3]
        assert g < r <= b and g > 200, n


def test_stone_leans_lavender_with_clear_lines(both):
    for n in ("stone", "deepslate", "andesite"):
        r, g, b = tex(both[1], f"block/{n}")[..., :3].reshape(-1, 3).mean(0)
        assert g < r < b and g + 6 < b < g + 40, n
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
