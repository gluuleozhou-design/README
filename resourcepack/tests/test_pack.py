import io
import json
import zipfile

import numpy as np
import pytest
from PIL import Image

from cryo import pack
from cryo.themes import ICE


@pytest.fixture(scope="session")
def z(v, tmp_path_factory):
    return zipfile.ZipFile(pack.build(v.version, tmp_path_factory.mktemp("dist")))


def load(z, p):
    return json.loads(z.read(p))


def test_declares_the_right_version(v, z):
    p = load(z, "pack.mcmeta")["pack"]
    if v.version == "1.21.4":
        assert p["pack_format"] == 46
    else:
        assert (p["min_format"], p["max_format"]) == (75, 75)
    assert Image.open(io.BytesIO(z.read("pack.png"))).size == (128, 128)


def test_pop_and_blast_particles_are_invisible(v, z):
    hidden = {"totem_of_undying", "explosion", "poof", "smoke", "large_smoke"}
    got = {n.split("/")[-1][:-5] for n in z.namelist() if n.startswith("assets/minecraft/particles/")}
    assert got == hidden | {"entity_effect", "reverse_portal"}
    for n in hidden:
        assert load(z, f"assets/minecraft/particles/{n}.json") == {"textures": ["cryo:blank"]}
    im = Image.open(io.BytesIO(z.read("assets/cryo/textures/particle/blank.png"))).convert("RGBA")
    assert np.asarray(im)[..., 3].max() == 0


def test_potion_swirls_are_small_dots(z):
    """After a pop your own swirls float right in front of the camera, so the visible part has to be tiny."""
    assert load(z, "assets/minecraft/particles/entity_effect.json") == {"textures": ["cryo:dot"]}
    a = np.asarray(Image.open(io.BytesIO(z.read("assets/cryo/textures/particle/dot.png"))).convert("RGBA"))[..., 3]
    ys, xs = np.nonzero(a)
    assert 0 < np.ptp(xs) + 1 <= a.shape[1] / 16 and 0 < np.ptp(ys) + 1 <= a.shape[0] / 16


def test_only_the_crystal_glows(v, z):
    src = z.read("assets/minecraft/shaders/core/entity.fsh").decode()
    size = Image.open(io.BytesIO(z.read("assets/minecraft/textures/entity/end_crystal/end_crystal.png"))).size
    assert src.count("ivec2({}, {})".format(*size)) == 1
    assert src.replace(pack.GLOW, "") == v.read("shaders/core/entity.fsh").decode()
    # The size is how the shader recognizes the crystal, so nothing else may share it.
    others = [n for n in v.names("textures/") if n.endswith(".png") and v.image(n).size == size]
    assert not others and size[0] & (size[0] - 1)  # texture sheets the game builds are powers of two


def test_lighting_is_tinted_but_not_brightened(v, z):
    src = z.read("assets/minecraft/shaders/core/lightmap.fsh").decode()
    assert src.count("Cryo tint") == 1
    assert src.replace(pack.tint(ICE), "") == v.read("shaders/core/lightmap.fsh").decode()
    assert max(ICE.tint) == ICE.tint[2] == 1.0


def test_every_model_reference_exists(v, z):
    names = set(z.namelist())

    def exists(kind, ref, ext):
        path = ref.split(":")[-1]
        return ref.startswith("builtin/") or path.startswith("builtin/") or f"{kind}/{path}{ext}" in v.files or \
            f"assets/minecraft/{kind}/{path}{ext}" in names

    n = 0
    for p in names:
        if p.startswith("assets/minecraft/models/"):
            m = load(z, p)
            n += 1
            assert "parent" not in m or exists("models", m["parent"], ".json"), (p, m["parent"])
            for t in m.get("textures", {}).values():
                t = t["sprite"] if isinstance(t, dict) else t
                assert t.startswith("#") or exists("textures", t, ".png"), (p, t)
    assert n > 20


def test_animation_strips_are_whole_frames(z):
    for p in z.namelist():
        if p.startswith("assets/minecraft/textures/block/") and p.endswith(".png"):
            im = Image.open(io.BytesIO(z.read(p)))
            assert im.height % im.width == 0, p
            assert im.height == im.width or p + ".mcmeta" in z.namelist(), p


def test_same_look_in_both_versions(tmp_path):
    a, b = (zipfile.ZipFile(pack.build(x, tmp_path)) for x in ("1.21.4", "1.21.11"))
    for n in ("textures/entity/end_crystal/end_crystal.png", "sounds/item/totem/use_totem.ogg",
              "textures/block/stone.png"):
        assert a.read("assets/minecraft/" + n) == b.read("assets/minecraft/" + n)


def test_enchantment_shimmer_is_soft_steel_blue_with_no_purple(v, z):
    names = [n for n in v.names("textures/misc/enchanted_glint") if n.endswith(".png")]
    assert len(names) == 2
    for n in names:
        old = np.asarray(v.image(n).convert("RGB")).astype(int)
        new = np.asarray(Image.open(io.BytesIO(z.read(f"assets/minecraft/{n}"))).convert("RGB")).astype(int)
        assert (new[..., 0] <= new[..., 1]).all() and (new[..., 1] <= new[..., 2]).all()  # blue everywhere
        assert np.abs(new[..., 2] - old[..., 2] * 0.78).max() <= 1  # same pattern, softer than vanilla
        assert new[..., 0].mean() > new[..., 2].mean() * 0.35  # silvery, not pure blue
        assert z.read(f"assets/minecraft/{n}.mcmeta") == v.read(f"{n}.mcmeta")


def test_hidden_particles_cannot_show_slivers_of_other_images(v, z):
    """The game packs particle images side by side, largest first, and can sample one pixel over the edge.

    So the blank one comes first (largest, then by name) and its three neighbors are blank as well."""
    ours = {n.split("/")[-1][:-4]: Image.open(io.BytesIO(z.read(n))).convert("RGBA") for n in z.namelist()
            if n.startswith("assets/cryo/textures/particle/")}
    big = max(max(v.image(n).size) for n in v.names("textures/particle/") if n.endswith(".png"))
    blank = {n: im for n, im in ours.items() if n.startswith("blank")}
    assert len(blank) == 4 and min(blank) == "blank"
    for im in blank.values():
        assert min(im.size) > big and np.asarray(im)[..., 3].max() == 0


def test_charged_anchor_sparks_are_blue(v, z):
    """The game multiplies this particle's image by purple (0.9, 0.3, 1.0), so the image has to cancel that out."""
    names = load(z, "assets/minecraft/particles/reverse_portal.json")["textures"]
    assert len(names) == len(v.json("particles/reverse_portal.json")["textures"])
    for n in names:
        a = np.asarray(Image.open(io.BytesIO(z.read(f"assets/cryo/textures/particle/{n.split(':')[1]}.png"))).convert("RGBA"))
        c = a[a[..., 3] > 0][:, :3] * (0.9, 0.3, 1.0)
        assert len(c) and (c[:, 2] > c[:, 1]).all() and (c[:, 1] > c[:, 0]).all()
