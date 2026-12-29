"""Shared colors, and the one rule every block follows: its own color plus a little frost."""
import math

LAVENDER = (195, 187, 250)
SKY = (160, 208, 255)
PERIWINKLE = (176, 190, 255)
VIOLET = (150, 128, 255)
AZURE = (96, 178, 255)
CYAN = (120, 232, 255)
ICE = (242, 246, 255)

FROST, AMOUNT, STRONG = (140, 180, 255), 0.17, 0.28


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


def frost(rgb, amount=AMOUNT):
    return mix(rgb[:3], FROST, amount)
