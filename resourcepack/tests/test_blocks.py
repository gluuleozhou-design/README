import json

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


def test_biomes_cannot_recolor_grass_or_leaves(out):
    for m in ("grass_block", "leaves", "short_grass", "tall_grass_bottom", "tall_grass_top", "fern"):
        assert "tint" not in json.dumps(out[f"models/block/{m}.json"]), m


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
