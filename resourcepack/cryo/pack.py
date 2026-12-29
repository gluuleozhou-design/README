"""Puts everything together into one zip per game version."""
import io
import json
import zipfile
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw

from . import blocks, models, pvp, sounds
from .palette import ICE, LAVENDER, SKY, VIOLET, mix
from .vanilla import Vanilla

DESCRIPTION = "\u00a7b\u00a7lCryo \u00a7d{}\n\u00a77Crystal PvP, lavender ice"
META = {
    "1.21.4": {"pack_format": 46},
    "1.21.11": {"min_format": 75, "max_format": 75},
}
# 1.21.11 adds debris smoke to explosions, using these two extra particles.
HIDDEN = {"1.21.4": ("totem_of_undying", "explosion"), "1.21.11": ("totem_of_undying", "explosion", "poof", "smoke")}

TINT_COLOR = (0.80, 0.87, 1.0)
TINT = """    // Cryo tint: same brightness as vanilla, colored lavender-blue
    color = mix(color, max(color.r, max(color.g, color.b)) * vec3({:.2f}, {:.2f}, {:.2f}), 0.8);

""".format(*TINT_COLOR)


def lightmap(v):
    src = v.read("shaders/core/lightmap.fsh").decode()
    end = "    fragColor = vec4(color, 1.0);"
    if src.count(end) != 1:
        raise ValueError(f"{v.version}: lightmap shader layout changed")
    return src.replace(end, TINT + end)


def icon():
    im = Image.new("RGBA", (128, 128))
    d = ImageDraw.Draw(im)
    for y in range(128):
        d.line([(0, y), (127, y)], fill=(*mix(mix(VIOLET, LAVENDER, 0.45), SKY, y / 127), 255))
    top, left, right = (30, 29, 62), (13, 12, 27), (20, 19, 42)
    cx, cy, w, h = 64, 84, 42, 21
    d.polygon([(cx, cy - h), (cx + w, cy), (cx, cy + h), (cx - w, cy)], fill=top)
    d.polygon([(cx - w, cy), (cx, cy + h), (cx, 128), (cx - w, 128)], fill=left)
    d.polygon([(cx + w, cy), (cx, cy + h), (cx, 128), (cx + w, 128)], fill=right)
    d.line([(cx - w, cy), (cx, cy + h), (cx + w, cy), (cx, cy - h), (cx - w, cy)], fill=ICE, width=2)
    d.line([(cx, cy + h), (cx, 128)], fill=ICE, width=2)
    c = pvp.crystal_icon().resize((96, 96), Image.NEAREST)
    im.alpha_composite(c, (16, 1))
    return im


@lru_cache(maxsize=1)
def _sounds():
    return sounds.build()


def contents(version):
    v = Vanilla(version)
    files = {**blocks.build(v), **pvp.build(v), **_sounds()}
    for n, m in models.build(v).items():
        if n in files:
            raise ValueError(f"two sources for {n}")
        files[n] = m
    for p in HIDDEN[version]:
        files[f"particles/{p}.json"] = {"textures": ["cryo:blank"]}
    files["shaders/core/lightmap.fsh"] = lightmap(v)
    out = {f"assets/minecraft/{k}": x for k, x in files.items()}
    out["assets/cryo/textures/particle/blank.png"] = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    out["pack.mcmeta"] = {"pack": {"description": DESCRIPTION.format(version), **META[version]}}
    out["pack.png"] = icon()
    return out


def _bytes(x):
    if isinstance(x, Image.Image):
        b = io.BytesIO()
        x.save(b, "PNG", optimize=True)
        return b.getvalue()
    if isinstance(x, (dict, list)):
        return json.dumps(x, separators=(",", ":"), ensure_ascii=False).encode()
    return x.encode() if isinstance(x, str) else x


def build(version, out_dir):
    out = Path(out_dir) / f"Cryo-{version}.zip"
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, x in sorted(contents(version).items()):
            z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), _bytes(x), zipfile.ZIP_DEFLATED)
    return out
