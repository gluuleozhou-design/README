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


def test_no_fire_on_screen_and_flat_square_fire_on_blocks(v, out):
    assert tex(out, "block/fire_1")[..., 3].max() == 0
    for n in ("fire_0", "soul_fire_0", "soul_fire_1"):
        a = tex(out, f"block/{n}")
        assert a.shape[0] == a.shape[1]
        rows = (a[..., 3] > 0)
        assert (rows.all(1) | ~rows.any(1)).all()  # a straight strip, no flame shapes
        assert 0 < rows.any(1).mean() <= 1 / 16
    fire_models = [n for n in v.names("models/block/") if "block/fire_1" in v.read(n).decode()]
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
    assert 0.05 < (glass[..., 3] > 0).mean() < 0.15
    assert 0.05 < (core[..., 3] > 0).mean() < 0.35
    assert core[4 * u, 4 * u, 3] == 255 and glass[4 * u, 4 * u, 3] == 0


def test_obsidian_is_dark_and_crying_obsidian_is_obvious(out):
    o, c = tex(out, "block/obsidian"), tex(out, "block/crying_obsidian")
    assert o[4:-4, 4:-4, :3].max() < 50
    purple = (c[..., 2] > 180) & (c[..., 0] > c[..., 1] + 30)
    assert 0.06 < purple.mean() < 0.5


def test_anchor_ring_is_black_or_lit_and_one_charge_is_enough(out):
    off, *on = (tex(out, f"block/respawn_anchor_side{i}")[..., :3] for i in range(5))
    for s in on[1:]:
        assert (s == on[0]).all()
    ring = (off != on[0]).any(-1)
    assert 0.1 < ring.mean() < 0.4
    assert off[ring].max() < 25  # black when empty
    lit = on[0][ring]
    assert lit.mean() > 150 and (lit[:, 0] > lit[:, 1]).all()  # lavender, not light blue
    # Everything around the ring is the same family as obsidian
    assert on[0][~ring].mean() < tex(out, "block/obsidian")[..., :3].mean() * 1.6


def test_totem_is_the_vanilla_one_with_a_frosty_tint(v, out):
    old, new = np.asarray(v.image("textures/item/totem_of_undying.png")).astype(int), tex(out, "item/totem_of_undying")
    assert (old[..., 3] == new[..., 3]).all()
    s = old[..., 3] > 0
    diff = np.abs(old[s][:, :3] - new[s][:, :3])
    assert 5 < diff.mean() < 45
    assert (new[s][:, 2] - old[s][:, 2]).mean() > (new[s][:, 0] - old[s][:, 0]).mean() + 10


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
        assert t[hand]["scale"][0] <= 0.6 * g["firstperson_righthand"]["scale"][0]
    assert t["fixed"]["scale"][0] <= 0.2
    assert "gui" not in t
