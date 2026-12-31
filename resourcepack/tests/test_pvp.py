import json

import numpy as np
import pytest

from cryo.palette import lab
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
        c = a[rows]
        assert (c[:, 2] >= c[:, 1]).all() and (c[:, 1] > c[:, 0]).all()  # blue, no purple
    fire_models = [n for n in v.names("models/block/") if "block/fire_1" in v.read(n).decode()]
    assert fire_models
    for n in fire_models:
        assert "fire_1" not in json.dumps(out[n])


def is_blue(c):
    """Ice to blue, never violet."""
    return (c[..., 2] >= c[..., 1]).all() and (c[..., 1] > c[..., 0]).all()


def blueness(a):
    a = a.reshape(-1, 4)
    return np.maximum(0, -lab(a[a[:, 3] > 0][:, :3])[:, 2]).mean()


def test_blue_is_an_accent_and_not_a_wash(out):
    """The user found these too blue at 0.15 (crystal icon), 0.08 (totem, anchor top), 0.09 (fire) and 0.10 (glowstone)."""
    for n, most in (("item/end_crystal", 0.1), ("item/totem_of_undying", 0.055), ("block/fire_0", 0.06),
                    ("block/respawn_anchor_side0", 0.04), ("block/respawn_anchor_side1", 0.05),
                    ("block/respawn_anchor_top", 0.058), ("block/respawn_anchor_bottom", 0.036)):
        assert 0.02 < blueness(tex(out, n)) < most, n
    ring = tex(out, "block/respawn_anchor_side1")[5, 7]
    assert ring[2] > ring[0] + 60  # the charge itself is still clearly blue


def test_crystal_is_blue_wire_cubes_with_nothing_solid(out):
    """Outer glass, inner glass (the same texture, drawn smaller by the game) and a thinner small cube at the core."""
    t = tex(out, "entity/end_crystal/end_crystal")
    h, w = t.shape[:2]
    assert w == 2 * h
    u = w // 64
    assert set(np.unique(t[..., 3])) <= {0, 255}
    glass, core = t[8 * u:16 * u, 0:8 * u], t[8 * u:16 * u, 32 * u:40 * u]
    assert 0.12 < (glass[..., 3] > 0).mean() < 0.2
    assert 0.08 < (core[..., 3] > 0).mean() < (glass[..., 3] > 0).mean() * 0.8
    for face in (glass, core):
        assert face[u:-u, u:-u, 3].max() == 0  # no box
        assert is_blue(face[face[..., 3] > 0])


@pytest.mark.parametrize("cube", (0, 4))  # glass, core
def test_crystal_gradient_is_strong_and_has_no_seams(out, cube):
    t = tex(out, "entity/end_crystal/end_crystal")[..., :3]
    n = t.shape[1] // 8
    down, up, west, north, east, south = (t[y * n:(y + 1) * n, (cube + x) * n:(cube + x + 1) * n]
                                          for x, y in ((1, 0), (2, 0), (0, 1), (1, 1), (2, 1), (3, 1)))
    # Faces that meet along an edge of the cube, as the game folds them
    for a, b in ((west[:, -1], north[:, 0]), (north[:, -1], east[:, 0]), (east[:, -1], south[:, 0]),
                 (south[:, -1], west[:, 0]), (down[-1], north[0]), (up[-1], north[-1])):
        assert np.abs(a - b).max() <= 12
    lines = np.concatenate([f[0] for f in (down, up, west, north, east, south)] + [f[-1] for f in (up, north, south)])
    assert lines[:, 0].max() - lines[:, 0].min() > 120 and lines[:, 1].max() - lines[:, 1].min() > 120


def test_crystal_icon_is_the_vanilla_one_in_the_crystals_colors(v, out):
    old, new = np.asarray(v.image("textures/item/end_crystal.png").convert("RGBA")), tex(out, "item/end_crystal")
    assert (old[..., 3] == new[..., 3]).all()
    assert is_blue(new[new[..., 3] > 0])
    assert np.abs(new[1, 1, :3] - new[14, 14, :3]).max() > 100  # the frame has the gradient
    gem = new[3:13, 3:13]
    assert len(np.unique(gem[gem[..., 3] > 0], axis=0)) >= 6  # the gem keeps its shading


def test_obsidian_is_dark_and_crying_obsidian_is_obvious(out):
    o, c = tex(out, "block/obsidian"), tex(out, "block/crying_obsidian")
    assert o[4:-4, 4:-4, :3].max() < 50
    purple = (c[..., 2] > 180) & (c[..., 0] > c[..., 1] + 30)
    assert 0.06 < purple.mean() < 0.5


def test_anchor_has_a_little_detail_but_stays_calm(out):
    """Shaded and checkered was too bulky, fully flat was too barren. So: a faint engraving, no strong contrast."""
    for n in ("side0", "side1", "top", "top_off", "bottom"):
        a = tex(out, f"block/respawn_anchor_{n}")
        assert a.shape[1] == 16, n
    side = tex(out, "block/respawn_anchor_side0")[..., :3]
    face = side[7:13, 1:15].reshape(-1, 3)  # under the V
    assert 3 <= len(np.unique(face, axis=0)) <= 5
    assert np.ptp(lab(face)[:, 0]) < 0.14
    assert (side == side[:, ::-1]).all()


def test_charged_anchor_top_is_a_dark_opening_with_thin_swirls(out):
    a = tex(out, "block/respawn_anchor_top")[..., :3].astype(int)
    frames = a.reshape(-1, 16, 16, 3)
    inside = frames[:, 2:14, 2:14].mean(-1)
    for f in inside:
        assert 0.1 < (f > 110).mean() < 0.35
    assert is_blue(a[a.max(-1) > 90])
    assert all((frames[i] != frames[i - 1]).any() for i in range(len(frames)))  # it moves


def test_anchor_ring_is_black_or_lit_and_one_charge_is_enough(out):
    off, *on = (tex(out, f"block/respawn_anchor_side{i}")[..., :3] for i in range(5))
    for s in on[1:]:
        assert (s == on[0]).all()
    ring = (off != on[0]).any(-1)
    assert 0.1 < ring.mean() < 0.2  # a small V under a thin band
    assert not ring[6:13].any()  # it ends in the upper third
    assert ring[2].all() and not ring[:2].any()  # goes all the way around the block, under a slim rim
    assert off[ring].max() < 25
    lit = on[0][ring]
    assert lit.mean() > 150 and is_blue(lit)
    assert on[0][~ring].mean() < 60  # the rest stays dark
    for n in ("side0", "side1", "top", "top_off", "bottom"):
        a = tex(out, f"block/respawn_anchor_{n}")
        assert (a[..., 1] > a[..., 0]).all(), n  # no purple left


def test_anchor_rim_is_two_pixels_on_top(out):
    lit, off = tex(out, "block/respawn_anchor_top")[:16, :, :3], tex(out, "block/respawn_anchor_top_off")[..., :3]
    same = (lit == off).all(-1)
    assert same[:2].all() and same[-2:].all() and same[:, :2].all() and same[:, -2:].all()
    assert off[2:14, 2:14].max() < 25


def test_totem_is_the_vanilla_one_in_ice_with_green_eyes(v, out):
    old, new = np.asarray(v.image("textures/item/totem_of_undying.png")).astype(int), tex(out, "item/totem_of_undying")
    assert (old[..., 3] == new[..., 3]).all()
    s = old[..., 3] > 0
    o, n = old[s][:, :3], new[s][:, :3]
    assert n[:, 2].mean() > n[:, 0].mean() + 30  # clearly icy
    eyes = o[:, 1] > o[:, 0] + 40
    assert eyes.any() and (n[eyes][:, 1] > n[eyes][:, 0] + 20).all() and (n[eyes][:, 1] > n[eyes][:, 2]).all()
    light = lambda c: c @ (0.299, 0.587, 0.114)
    assert np.corrcoef(light(o), light(n))[0, 1] > 0.95  # same shapes and shading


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
