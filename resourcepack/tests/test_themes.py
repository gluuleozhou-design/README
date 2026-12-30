"""The lavender version is the ice version with its blue turned lavender, and nothing else."""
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
    assert set(ice) == set(lav)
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
    for n in ("blue_wool", "light_blue_concrete", "diamond_block", "lapis_block", "oak_planks", "red_wool", "netherrack",
              "grass_block_top", "blue_ice"):
        a, b = (colors(tex(x, f"block/{n}")).mean(0) for x in both)
        assert np.abs(a - b).max() < 0.012, n


def test_stone_leans_lavender_with_clear_lines(both):
    for n in ("stone", "deepslate", "andesite"):
        r, g, b = tex(both[1], f"block/{n}")[..., :3].reshape(-1, 3).mean(0)
        assert g < r < b < g + 25, n
    lines = colors(tex(both[1], "block/stone_bricks"))
    top = lines[np.hypot(lines[:, 1], lines[:, 2]).argmax()]
    assert np.hypot(*top[1:]) > 0.045 and top[1] > 0


def test_charged_anchor_does_not_look_like_crying_obsidian(both):
    """Both are purple now. You can only place crystals on one of them."""
    a, b = (colors(tex(both[1], n)).mean(0) for n in ("block/respawn_anchor_side1", "block/crying_obsidian"))
    assert a[0] - b[0] > 0.12  # much lighter


def test_building_one_does_not_leak_into_the_other(v, both):
    again = pack.contents(v.version)
    n = "assets/minecraft/textures/block/stone_bricks.png"
    assert (np.asarray(again[n]) == np.asarray(both[0][n])).all()


def test_zip_names(tmp_path):
    assert pack.filename("1.21.4", ICE) == "Cryo-1.21.4.zip"
    assert pack.filename("1.21.4", LAVENDER) == "Cryo-Lavender-1.21.4.zip"
