"""Shared colors, and the one rule every block follows: its own color, richer, with blue only in the grays."""
import math
from contextlib import contextmanager

import numpy as np
from PIL import Image

from . import themes

PERIWINKLE = (176, 190, 255)
CYAN = (120, 232, 255)
ICE = (242, 246, 255)

COOL, COOLER = 0.010, 0.017  # how much blue a gray gets; COOLER is for stone and ores
_now = themes.ICE


@contextmanager
def themed(theme):
    """Everything drawn inside this block comes out in the given theme."""
    global _now
    before, _now = _now, theme
    try:
        yield
    finally:
        _now = before


def theme():
    return _now


def accent():
    return np.array(_now.accent)


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def _lin(c):
    c /= 255
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def _srgb(c):
    return 12.92 * c if c <= 0.0031308 else 1.055 * c ** (1 / 2.4) - 0.055


def to_oklab(rgb):
    r, g, b = (_lin(x) for x in rgb[:3])
    l = (0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b) ** (1 / 3)
    m = (0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b) ** (1 / 3)
    s = (0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b) ** (1 / 3)
    return (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)


def _raw(L, C, h):
    a, b = C * math.cos(math.radians(h)), C * math.sin(math.radians(h))
    l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3
    m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3
    s = (L - 0.0894841775 * a - 1.2914855480 * b) ** 3
    return (4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)


def oklch(L, C, h):
    """sRGB color, easing chroma down until it fits the screen gamut."""
    while C > 0 and not all(-1e-4 <= x <= 1.0001 for x in _raw(L, C, h)):
        C -= 0.004
    return tuple(round(255 * _srgb(min(1, max(0, x)))) for x in _raw(L, max(C, 0), h))


def lightness(rgb):
    return to_oklab(rgb)[0]


def shade(rgb, dl):
    """Same hue, lighter (dl > 0) or darker (dl < 0)."""
    L, a, b = to_oklab(rgb)
    return oklch(min(0.985, max(0.05, L + dl)), math.hypot(a, b), math.degrees(math.atan2(b, a)))


_TO_LMS = np.array(((0.4122214708, 0.5363325363, 0.0514459929), (0.2119034982, 0.6806995451, 0.1073969566),
                    (0.0883024619, 0.2817188376, 0.6299787005)))
_TO_LAB = np.array(((0.2104542553, 0.7936177850, -0.0040720468), (1.9779984951, -2.4285922050, 0.4505937099),
                    (0.0259040371, 0.7827717662, -0.8086757660)))


def lab(rgb):
    """to_oklab for whole arrays."""
    c = np.asarray(rgb, float) / 255
    c = np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4)
    return np.cbrt(c @ _TO_LMS.T) @ _TO_LAB.T


def from_lab(x):
    c = np.clip((x @ np.linalg.inv(_TO_LAB).T) ** 3 @ np.linalg.inv(_TO_LMS).T, 0, 1)
    return np.where(c <= 0.0031308, 12.92 * c, 1.055 * c ** (1 / 2.4) - 0.055) * 255


def grade(rgb, cool=COOL):
    """The pack's color rule, for one color or a whole array. Themes set how strong it is.

    Dull colors get richer, strong ones stay as they are. Blue goes into the grays, which have no color of their own;
    a brown or a red would only turn muddy from it."""
    x = lab(np.asarray(rgb, float)[..., :3])
    ab = x[..., 1:]
    chroma = np.hypot(ab[..., 0], ab[..., 1])[..., None]
    gray = np.exp(-(chroma / 0.045) ** 2)
    rest = _now.wash * np.exp(-(chroma / _now.fade) ** 4)
    blue = cool * _now.gray * (gray + rest * (1 - gray))
    ab = ab * (1 + 0.2 * np.exp(-(chroma / 0.16) ** 2)) + accent() * blue
    light = np.minimum(x[..., :1], 1 - 1.5 * blue)  # pure white has no room for any color
    if _now.milk:  # softened with purplish white: dark blocks less, so black stays black, and strong colors hardly
        part = _now.milk * np.minimum(1, light / 0.6) * np.exp(-(chroma / _now.fade) ** 4)
        L, a, b = to_oklab(_now.cream) if cool else (1, 0, 0)  # biome colors are multiplied in later, so those stay gray
        light, ab = light + part * (L - light), ab + part / 2 * (np.array((a, b)) - ab)  # half, so browns stay warm
    out = from_lab(np.concatenate([light, ab], -1))
    return tuple(int(round(float(c))) for c in out) if out.ndim == 1 else out


def groove(rgb, dl):
    """A darker line leaning toward the totem's deep blue. Between gray bricks and tiles it is really blue."""
    L, a, b = to_oklab(rgb)
    gray = math.exp(-(math.hypot(a, b) / 0.045) ** 2)
    x = np.array((max(0.05, L - dl), *(np.array((a, b)) * 0.75 + accent() * (0.028 + 0.034 * gray))))
    return tuple(int(round(float(c))) for c in from_lab(x))


def turn(rgb):
    """Blue to the theme's color, equally light. Greens, reds and violets are left alone. Takes one color or an array."""
    if _now.hue is None:
        return rgb
    x = lab(np.asarray(rgb, float)[..., :3])
    hue, chroma = np.degrees(np.arctan2(x[..., 2], x[..., 1])) % 360, np.hypot(x[..., 1], x[..., 2])
    new = np.radians(np.where((hue > 195) & (hue < 290), _now.hue + (hue - 250) * 0.15, hue))
    for _ in range(40):  # some light blues have no equally strong lavender on a screen
        out = np.stack([x[..., 0], chroma * np.cos(new), chroma * np.sin(new)], -1)
        over = np.abs(lab(from_lab(out)) - out).max(-1) > 0.004
        if not over.any():
            break
        chroma = np.where(over, chroma * 0.96, chroma)
    out = from_lab(out).round()
    return tuple(int(c) for c in out) if out.ndim == 1 else out


def turned(im):
    """turn() for an image."""
    if _now.hue is None:
        return im
    a = np.asarray(im.convert("RGBA"))
    out = np.dstack([turn(a[..., :3]).clip(0, 255), a[..., 3]]).astype("uint8")
    out[a[..., 3] == 0] = 0
    return Image.fromarray(out, "RGBA")
