import json

import numpy as np
import pytest

from cryo import models, pvp


@pytest.fixture(scope="session")
def out(v):
    return pvp.build(v)


@pytest.fixture(scope="session")
def mod(v):
    return models.build(v)


def tex(out, name):
    return np.asarray(out[f"textures/{name}.png"].convert("RGBA")).astype(int)


def test_no_fire_on_screen_but_low_fire_on_blocks(v, out):
    assert tex(out, "block/fire_1")[..., 3].max() == 0
    im = out["textures/block/fire_0.png"]
    frames = np.asarray(im)[..., 3].reshape(-1, im.width, im.width)
    for f in frames:
        rows = np.flatnonzero(f.any(1))
        assert rows.size and rows[0] >= im.width * 0.7
    fire_models = [n for n in v.names("models/block/") if "fire_1" in v.read(n).decode() and "soul" not in n]
    assert fire_models
    for n in fire_models:
        assert "fire_1" not in json.dumps(out[n])


def test_crystal_is_a_see_through_wireframe(out):
    t = tex(out, "entity/end_crystal/end_crystal")
    h, w = t.shape[:2]
    assert w == 2 * h
    u = w // 64
    assert set(np.unique(t[..., 3])) <= {0, 255}
    glass, core = t[8 * u:16 * u, 0:8 * u], t[8 * u:16 * u, 32 * u:40 * u]
    assert 0.05 < (glass[..., 3] > 0).mean() < 0.4
    assert 0.05 < (core[..., 3] > 0).mean() < 0.6
    assert core[4 * u, 4 * u, 3] == 255 and glass[4 * u, 4 * u, 3] == 0


def test_obsidian_is_dark_and_crying_obsidian_is_obvious(out):
    o, c = tex(out, "block/obsidian"), tex(out, "block/crying_obsidian")
    assert o[4:-4, 4:-4, :3].max() < 50
    cyan = (c[..., 2] > 180) & (c[..., 1] > 150)
    assert 0.06 < cyan.mean() < 0.5


def test_anchor_charge_reads_at_a_glance(out):
    s = [tex(out, f"block/respawn_anchor_side{i}")[..., :3].mean() for i in range(5)]
    assert s[1] > s[0] * 1.35
    assert s[1] < s[2] < s[3] < s[4]
    im = out["textures/block/respawn_anchor_top.png"]
    assert np.asarray(im)[..., :3].mean() > 2 * tex(out, "block/respawn_anchor_top_off")[..., :3].mean()


def test_held_items_shrink_in_both_hands_and_hotbar_stays(v, mod):
    for n in ("item/generated", "item/handheld", "block/block", "item/bow"):
        new, old = mod[f"models/{n}.json"]["display"], v.json(f"models/{n}.json")["display"]
        for hand in ("firstperson_righthand", "firstperson_lefthand"):
            if hand in old:
                assert 0.55 <= new[hand]["scale"][0] / old[hand]["scale"][0] <= 0.65
        assert new.get("gui") == old.get("gui")


def test_every_model_that_sets_a_held_size_is_shrunk(v, mod):
    for n in v.names("models/"):
        if "firstperson" in v.read(n).decode():
            assert n in mod, n


def test_totem_is_smaller_than_other_items_and_pop_is_a_small_flash(v, mod):
    t, g = mod["models/item/totem_of_undying.json"]["display"], mod["models/item/generated.json"]["display"]
    for hand in ("firstperson_righthand", "firstperson_lefthand"):
        assert t[hand]["scale"][0] < g["firstperson_righthand"]["scale"][0]
    assert t["fixed"]["scale"][0] <= 0.2
    assert "gui" not in t
