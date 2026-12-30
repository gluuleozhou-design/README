"""Puts everything together into one zip per game version."""
import io
import json
import zipfile
from functools import lru_cache
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

from . import blocks, models, pvp, sounds
from .palette import ICE, mix, theme as current, themed
from .themes import ICE as ICE_THEME
from .vanilla import Vanilla

META = {
    "1.21.4": {"pack_format": 46},
    "1.21.11": {"min_format": 75, "max_format": 75},
}
# Poof and smoke: 1.21.11 adds them to explosions. Large smoke: big dark squares while you burn.
HIDDEN = ("totem_of_undying", "explosion", "poof", "smoke", "large_smoke")

TINT_AMOUNT = 0.3


def tint(theme):
    return """    // Cryo tint: same brightness as vanilla, slightly {}
    color = mix(color, max(color.r, max(color.g, color.b)) * vec3({:.2f}, {:.2f}, {:.2f}), {:.2f});

""".format(theme.cast, *theme.tint, TINT_AMOUNT)


# Crystals are drawn at full color with no shading, so their lines stay bright blue in shadow.
# The shader has no idea what it is drawing, so it goes by the texture's unique size.
GLOW = """    if (textureSize(Sampler0, 0) == ivec2({}, {})) {{ // Cryo crystal glow
        color = vec4(texture(Sampler0, texCoord0).rgb, 1.0);
    }}
""".format(64 * pvp.U, 32 * pvp.U)


def patched(v, shader, before, extra):
    src = v.read(f"shaders/core/{shader}").decode()
    if src.count(before) != 1:
        raise ValueError(f"{v.version}: {shader} layout changed")
    return src.replace(before, extra + before)


def icon(v):
    im = Image.new("RGBA", (128, 128))
    d = ImageDraw.Draw(im)
    for y in range(128):
        d.line([(0, y), (127, y)], fill=(*mix(*current().icon, y / 127), 255))
    top, left, right = (30, 29, 62), (13, 12, 27), (20, 19, 42)
    cx, cy, w, h = 64, 84, 42, 21
    d.polygon([(cx, cy - h), (cx + w, cy), (cx, cy + h), (cx - w, cy)], fill=top)
    d.polygon([(cx - w, cy), (cx, cy + h), (cx, 128), (cx - w, 128)], fill=left)
    d.polygon([(cx + w, cy), (cx, cy + h), (cx, 128), (cx + w, 128)], fill=right)
    d.line([(cx - w, cy), (cx, cy + h), (cx + w, cy), (cx, cy - h), (cx - w, cy)], fill=ICE, width=2)
    d.line([(cx, cy + h), (cx, 128)], fill=ICE, width=2)
    c = pvp.crystal_icon(v).resize((96, 96), Image.NEAREST)
    im.alpha_composite(c, (16, 1))
    return im


def shimmer(im):
    """The enchantment glint in silver with a hint of the theme's color. End crystals always have it, and vanilla's is purple."""
    a = np.asarray(im.convert("RGBA")).copy()
    b = a[..., 2].astype(float)
    for i, strength in enumerate(current().shimmer):
        a[..., i] = (b * strength).round()
    return Image.fromarray(a, "RGBA")


def spark(im):
    """Sparks over a charged anchor. The game tints them purple; this turns that into the theme's color."""
    a = np.asarray(im.convert("RGBA")).astype(float)
    a[..., :3] *= current().spark
    return Image.fromarray(a.round().astype("uint8"), "RGBA")


@lru_cache(maxsize=1)
def _sounds():
    return sounds.build()


def contents(version, theme=ICE_THEME):
    with themed(theme):
        return _contents(version, theme)


def _contents(version, theme):
    v = Vanilla(version)
    files = {**blocks.build(v), **pvp.build(v), **_sounds()}
    for n, m in models.build(v).items():
        if n in files:
            raise ValueError(f"two sources for {n}")
        files[n] = m
    for p in HIDDEN:
        files[f"particles/{p}.json"] = {"textures": ["cryo:blank"]}
    files["particles/entity_effect.json"] = {"textures": ["cryo:dot"]}
    files["particles/reverse_portal.json"] = {"textures": [f"cryo:spark_{i}" for i in range(8)]}
    for n in v.names("textures/misc/enchanted_glint"):
        files[n] = shimmer(v.image(n)) if n.endswith(".png") else v.read(n)
    files["shaders/core/lightmap.fsh"] = patched(v, "lightmap.fsh", "    fragColor = vec4(color, 1.0);", tint(theme))
    files["shaders/core/entity.fsh"] = patched(v, "entity.fsh", "    fragColor = ", GLOW)
    out = {f"assets/minecraft/{k}": x for k, x in files.items()}
    # The game can sample one pixel past an image's edge, which showed as thin dark slivers. Being the largest particle
    # images, these four are packed together in a corner, so everything next to "blank" is invisible too.
    for n in ("blank", "blank_1", "blank_2", "blank_3"):
        out[f"assets/cryo/textures/particle/{n}.png"] = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
    dot = Image.new("RGBA", (32, 32), (255, 255, 255, 0))
    dot.paste((255, 255, 255, 255), (15, 15, 17, 17))
    out["assets/cryo/textures/particle/dot.png"] = dot
    for i in range(8):
        out[f"assets/cryo/textures/particle/spark_{i}.png"] = spark(v.image(f"textures/particle/generic_{i}.png"))
    out["pack.mcmeta"] = {"pack": {"description": "\u00a7{}\u00a7l{} \u00a7{}{}\n\u00a77{}".format(
        theme.codes[0], theme.name, theme.codes[1], version, theme.line), **META[version]}}
    out["pack.png"] = icon(v)
    return out


def _bytes(x):
    if isinstance(x, Image.Image):
        b = io.BytesIO()
        x.save(b, "PNG", optimize=True)
        return b.getvalue()
    if isinstance(x, (dict, list)):
        return json.dumps(x, separators=(",", ":"), ensure_ascii=False).encode()
    return x.encode() if isinstance(x, str) else x


def filename(version, theme):
    return f"{theme.name.replace(' ', '-')}-{version}.zip"


def build(version, out_dir, theme=ICE_THEME):
    out = Path(out_dir) / filename(version, theme)
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, x in sorted(contents(version, theme).items()):
            z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), _bytes(x), zipfile.ZIP_DEFLATED)
    return out
