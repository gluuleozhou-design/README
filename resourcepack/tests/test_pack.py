import io
import json
import zipfile

import numpy as np
import pytest
from PIL import Image

from cryo import pack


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
    assert got == hidden | {"entity_effect"}
    for n in hidden:
        assert load(z, f"assets/minecraft/particles/{n}.json") == {"textures": ["cryo:blank"]}
    im = Image.open(io.BytesIO(z.read("assets/cryo/textures/particle/blank.png"))).convert("RGBA")
    assert np.asarray(im)[..., 3].max() == 0


def test_potion_swirls_are_small_dots(z):
    assert load(z, "assets/minecraft/particles/entity_effect.json") == {"textures": ["cryo:dot"]}
    a = np.asarray(Image.open(io.BytesIO(z.read("assets/cryo/textures/particle/dot.png"))).convert("RGBA"))[..., 3]
    assert 0 < (a > 0).mean() < 0.1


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
    assert src.replace(pack.TINT, "") == v.read("shaders/core/lightmap.fsh").decode()
    assert max(pack.TINT_COLOR) == 1.0 and pack.TINT_COLOR[2] == 1.0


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
