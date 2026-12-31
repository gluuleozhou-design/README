import json

import numpy as np
import pytest

from cryo import blocks
from cryo.palette import lab


@pytest.fixture(scope="session")
def out(v):
    return blocks.build(v)


def tex(out, name):
    return out[f"textures/block/{name}.png"]


def test_terrain_is_flat_and_simple(out):
    for n in ("stone", "dirt", "grass_block_top", "sand", "netherrack", "end_stone", "deepslate"):
        im = tex(out, n)
        assert im.size == (32, 32)
        assert len(im.getcolors()) <= 4, n


def test_terrain_materials_are_all_different(out):
    names = ("stone", "dirt", "grass_block_top", "sand", "netherrack", "end_stone", "deepslate", "snow", "bedrock")
    assert len({tex(out, n).getpixel((16, 16)) for n in names}) == len(names)


def test_blocks_keep_their_vanilla_color_and_are_not_washed_blue(v, out):
    for n in ("stone", "dirt", "sand", "netherrack", "end_stone", "deepslate", "oak_planks", "gravel", "bedrock",
              "cobblestone", "nether_bricks", "blackstone", "red_wool", "lime_concrete", "bricks", "terracotta"):
        old, new = (np.array(blocks.average(im)) for im in (v.image(f"textures/block/{n}.png"), tex(out, n)))
        assert np.abs(old - new).max() <= 26, (n, old, new)
        old, new = lab(old), lab(new)
        c_old, c_new = np.hypot(*old[1:]), np.hypot(*new[1:])
        if c_old > 0.03:
            assert c_new > c_old * 0.97, n  # as rich as vanilla or richer
        else:
            assert new[2] < old[2] and c_new < 0.045, n  # grays: a little blue


def test_ores_sit_in_exactly_the_same_stone(out):
    assert tex(out, "iron_ore").getpixel((30, 3)) == tex(out, "stone").getpixel((30, 3))
    assert tex(out, "deepslate_iron_ore").getpixel((30, 3)) == tex(out, "deepslate").getpixel((30, 3))


def test_grass_and_leaves_still_follow_the_biome(v, out):
    assert "models/block/grass_block.json" not in out and "models/block/leaves.json" not in out
    r, g, b, _ = tex(out, "grass_block_top").getpixel((16, 16))
    assert max(r, g, b) - min(r, g, b) < 40  # gray, the game multiplies the biome color in
    old, new = v.image("textures/colormap/grass.png").getpixel((50, 173)), out["textures/colormap/grass.png"].getpixel((50, 173))
    assert max(new[:3]) == new[1] and new[2] > old[2]  # cooler
    assert max(new[:3]) - min(new[:3]) >= 0.9 * (max(old[:3]) - min(old[:3]))  # but not grayer


def test_grass_tufts_are_low(out):
    for n in ("short_grass", "tall_grass_bottom", "fern"):
        box = tex(out, n).getchannel("A").getbbox()
        assert box and box[1] >= 32 * 2 / 3, n
    assert tex(out, "tall_grass_top").getchannel("A").getbbox() is None


def test_only_replaces_files_the_game_has(v, out):
    assert not [k for k in out if k not in v.files]


def test_colored_blocks_keep_their_color(out):
    r, g, b, _ = tex(out, "red_wool").getpixel((16, 16))
    assert r > g + 60 and r > b + 40
    r, g, b, _ = tex(out, "lime_concrete").getpixel((16, 16))
    assert g > r and g > b


def test_floors_line_up_instead_of_rotating(v, out):
    """Infested stone must match too, or it could be told apart from real stone."""
    for n in ("grass_block", "dirt", "stone", "infested_stone", "deepslate", "infested_deepslate", "sand", "bedrock"):
        variants = out[f"blockstates/{n}.json"]["variants"]
        assert not [k for k, m in variants.items() if isinstance(m, list)], n
    assert "blockstates/lily_pad.json" not in out


def test_covers_every_block_in_the_game(v, out):
    """Everything except the cracks shown while mining, and what pvp.py draws."""
    mine = {f"textures/block/{n}.png" for n in blocks.ELSEWHERE}
    left = {n for n in v.names("textures/block/") if n.endswith(".png")} - set(out) - mine
    assert all("destroy_stage" in n for n in left), sorted(left)[:20]
    for kind in ("chest", "bed", "shulker", "signs", "decorated_pot"):  # blocks the game draws like creatures
        files = [n for n in v.names(f"textures/entity/{kind}/") if n.endswith(".png")]
        assert files and all(n in out for n in files), kind
    assert "textures/item/oak_door.png" in out and "textures/item/lantern.png" in out  # their icons match


def test_simplified_textures_keep_their_shape_and_animation(v, out):
    for n in out:
        if not n.endswith(".png") or "block/" not in n and "entity/" not in n:
            continue
        old, new = v.image(n), out[n]
        if new.width == old.width and new.height == old.height:
            meta = n + ".mcmeta"
            assert (meta in v.files) == (meta in out), n
    for n in ("poppy", "oak_door_top", "ladder", "rail", "lantern", "campfire_fire"):
        old, new = (np.asarray(x.convert("RGBA"))[..., 3] for x in (v.image(f"textures/block/{n}.png"), tex(out, n)))
        assert (old == new).all(), n


def test_simplified_textures_really_are_simpler(v, out):
    colors = lambda im: len(im.convert("RGBA").getcolors(99999))
    names = [n for n in out if n.startswith("textures/block/") and n.endswith(".png")]
    fewer = [n for n in names if colors(out[n]) <= max(8, colors(v.image(n)))]
    assert len(fewer) > 0.95 * len(names)


def test_glowstone_is_bright_blue_and_not_mistaken_for_sea_lantern(out):
    g, s = tex(out, "glowstone"), tex(out, "sea_lantern")
    g, s = (np.asarray(x.convert("RGB")).astype(int) for x in (g, s))
    assert (g[..., 2] >= g[..., 1]).all() and (g[..., 1] >= g[..., 0]).all()
    mean = g.reshape(-1, 3).mean(0)
    assert mean[2] > mean[0] + 50 and mean[2] > 220
    assert np.abs(g[0] - s[0]).mean(0).max() > 50


def test_icons_of_tall_plants_are_not_empty(out):
    """The upper half of tall grass is blank, and vanilla uses that half as the icon."""
    for n in ("tall_grass", "large_fern"):
        texture = out[f"models/item/{n}.json"]["textures"]["layer0"].removeprefix("minecraft:")
        assert np.asarray(out[f"textures/{texture}.png"])[..., 3].any(), n
