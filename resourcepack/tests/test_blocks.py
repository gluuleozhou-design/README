import json

import numpy as np
import pytest

from cryo import blocks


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


def test_blocks_keep_their_vanilla_color(v, out):
    for n in ("stone", "dirt", "sand", "netherrack", "end_stone", "deepslate", "oak_planks", "gravel", "bedrock",
              "cobblestone", "nether_bricks", "blackstone", "red_wool", "lime_concrete", "bricks", "terracotta"):
        old, new = blocks.average(v.image(f"textures/block/{n}.png")), blocks.average(tex(out, n))
        limit = 52 if n in ("stone", "cobblestone", "deepslate") else 42  # these get a stronger tint
        assert max(abs(a - b) for a, b in zip(old, new)) <= limit, (n, old, new)
        assert new[2] - new[0] > old[2] - old[0], n


def test_grass_stone_cobble_and_ores_are_bluer_than_other_blocks(v, out):
    def shift(n):
        old, new = blocks.average(v.image(f"textures/block/{n}.png")), blocks.average(tex(out, n))
        return (new[2] - new[0]) - (old[2] - old[0])

    for n in ("stone", "cobblestone", "deepslate"):
        assert shift(n) > shift("andesite") * 1.3, n
    # Ores sit in exactly the same stone
    assert tex(out, "iron_ore").getpixel((30, 3)) == tex(out, "stone").getpixel((30, 3))
    assert tex(out, "deepslate_iron_ore").getpixel((30, 3)) == tex(out, "deepslate").getpixel((30, 3))
    at = (50, 173)
    old, grass, leaf = (x.getpixel(at) for x in (v.image("textures/colormap/grass.png"), out["textures/colormap/grass.png"],
                                                 out["textures/colormap/foliage.png"]))
    assert grass[2] - old[2] > 1.3 * (leaf[2] - v.image("textures/colormap/foliage.png").getpixel(at)[2])


def test_grass_and_leaves_still_follow_the_biome(v, out):
    assert "models/block/grass_block.json" not in out and "models/block/leaves.json" not in out
    r, g, b, _ = tex(out, "grass_block_top").getpixel((16, 16))
    assert max(r, g, b) - min(r, g, b) < 40  # gray, the game multiplies the biome color in
    old, new = v.image("textures/colormap/grass.png").getpixel((50, 173)), out["textures/colormap/grass.png"].getpixel((50, 173))
    assert max(new[:3]) == new[1] and new[2] > old[2]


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


def test_covers_a_lot(out):
    assert sum(k.startswith("textures/block/") for k in out) > 250


def test_glowstone_is_bright_blue_and_not_mistaken_for_sea_lantern(out):
    g, s = tex(out, "glowstone"), tex(out, "sea_lantern")
    g, s = (np.asarray(x.convert("RGB")).astype(int) for x in (g, s))
    assert (g[..., 2] >= g[..., 1]).all() and (g[..., 1] >= g[..., 0]).all()
    mean = g.reshape(-1, 3).mean(0)
    assert mean[2] > mean[0] + 50 and mean[2] > 220
    assert np.abs(g[0] - s[0]).mean(0).max() > 50
