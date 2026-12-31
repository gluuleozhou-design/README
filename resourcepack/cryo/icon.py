"""The menu picture: a crystal going off above obsidian. Light is added up in floating point, then fitted to the screen."""
import numpy as np
from PIL import Image, ImageDraw

from .palette import turn
from .pvp import GRADIENT

SIZE = 128  # the menu draws it without smoothing, and at the usual menu sizes this divides evenly
N = SIZE * 4
CORNERS = np.array([(x, y, z) for x in (-1, 1) for y in (-1, 1) for z in (-1, 1)]) / 2
EDGES = [(i, j) for i in range(8) for j in range(i) if (CORNERS[i] != CORNERS[j]).sum() == 1]


def spin(axis, degrees):
    x, y, z = np.array(axis, float) / np.linalg.norm(axis)
    c, s = np.cos(np.radians(degrees)), np.sin(np.radians(degrees))
    k = np.array(((0, -z, y), (z, 0, -x), (-y, x, 0)))
    return np.eye(3) + s * k + (1 - c) * k @ k


CAMERA = spin((1, 0, 0), 17)


def project(p):
    """World to picture: x and y in pixels, and how much bigger near things are."""
    p = np.asarray(p, float) @ CAMERA.T
    near = 5.2 / (5.2 - p[..., 2])
    return np.stack([N / 2 + p[..., 0] * near * N * 0.36, N * 0.5 - p[..., 1] * near * N * 0.36], -1), near


def light(rgb):
    return (np.asarray(rgb, float) / 255) ** 2.2


def blur(im, r):
    f = np.fft.rfftfreq(2 * N)[None, :], np.fft.fftfreq(2 * N)[:, None]
    g = np.exp(-2 * (np.pi * r) ** 2 * (f[0] ** 2 + f[1] ** 2))[..., None]
    pad = np.pad(im, ((N // 2, N // 2), (N // 2, N // 2), (0, 0)), "edge")
    out = np.fft.irfft2(np.fft.rfft2(pad, axes=(0, 1)) * g, axes=(0, 1))
    return out[N // 2:-N // 2, N // 2:-N // 2].clip(0)


def gradient(t):
    at = np.linspace(0, 1, len(GRADIENT))
    ramp = np.array([light(turn(c)) for c in GRADIENT])
    return np.stack([np.interp(t, at, ramp[:, i]) for i in range(3)], -1)


def icon():
    y, x = np.mgrid[0:N, 0:N] + 0.5
    heart = np.array((0, 0.27, 0))
    middle, _ = project(heart)
    dx, dy = (x - middle[0]) / N, (y - middle[1]) / N
    far, angle = np.hypot(dx, dy), np.arctan2(dy, dx)
    deep, glow = light(turn((26, 60, 190))), light(turn((92, 172, 255)))
    rng = np.random.default_rng(11)

    # Night with a burst of light behind the crystal
    im = 0.05 * deep + deep * np.exp(-(far / 0.34) ** 2)[..., None] * 0.9
    rays = sum(np.cos(angle * k + rng.uniform(0, 6.3)) / 3 for k in (7, 11, 13, 17, 23))
    rays = np.clip(rays, 0, None) ** 1.6 * np.exp(-(far / 0.42) ** 2) * np.clip(far / 0.12, 0, 1)
    im += glow * rays[..., None] * 0.5

    def polygon(points):
        m = Image.new("L", (N, N))
        ImageDraw.Draw(m).polygon([tuple(p) for p in points], fill=255)
        return np.asarray(m)[..., None] / 255.0

    def tube(im, a, b, wa, wb, colors, halo):
        """A glowing rod: solid in the middle, lighter along its center, with light spilling out around it."""
        ab = b - a
        t = np.clip(((x - a[0]) * ab[0] + (y - a[1]) * ab[1]) / max(ab @ ab, 1e-6), 0, 1)
        d = np.hypot(x - a[0] - t * ab[0], y - a[1] - t * ab[1])
        w = wa + (wb - wa) * t
        c = colors[0] + (colors[1] - colors[0]) * t[..., None]
        solid = np.clip(w - d + 0.5, 0, 1)[..., None]
        hot = np.exp(-(d / (w * 0.38)) ** 2)[..., None]
        im = im * (1 - solid) + (c * 1.05 + c.max(-1, keepdims=True) * hot * 0.55) * solid
        return im + c * (np.exp(-np.maximum(d - w, 0) / (w * 1.3)) * halo)[..., None] * (1 - solid)

    # Obsidian, corner first, lit from above by the crystal
    block = CORNERS * 1.3 @ spin((0, 1, 0), 45).T + (0, -1.4, 0)
    flat, _ = project(block)
    pick = lambda **k: [i for i in range(8) if all(np.sign(CORNERS[i]["xyz".index(a)]) == s for a, s in k.items())]
    order = lambda ids: sorted(ids, key=lambda i: np.arctan2(*(flat[i] - flat[ids].mean(0))[::-1]))
    top = flat[order(pick(y=1))]
    stone = light((17, 15, 33))
    front = [s for s in (dict(x=1), dict(x=-1), dict(z=1), dict(z=-1))]
    front = sorted(front, key=lambda s: -block[pick(**s)][:, 2].mean())[:2]
    seat, _ = project((0, -0.75, 0))
    for s, shade in zip(sorted(front, key=lambda s: block[pick(**s)][:, 0].mean()), (0.14, 0.3)):
        m = polygon(flat[order(pick(**s))])
        fall = np.exp(-np.clip((y - seat[1]) / N, 0, None) / 0.13)[..., None]
        im = im * (1 - m) + (stone * 0.7 + deep * shade * fall) * m
    m = polygon(top)
    pool = np.exp(-((x - seat[0]) / N / 0.14) ** 2 - ((y - seat[1]) / N / 0.055) ** 2)[..., None]
    im = im * (1 - m) + (stone + deep * 0.12 + glow * pool * 0.6) * m
    rim = glow * 0.95
    for i, j in EDGES:
        lid = min(block[i][1], block[j][1]) > -1
        upright = abs(block[i][1] - block[j][1]) > 1 and block[i][2] > -0.1  # the three that face us
        if lid or upright:
            ends = rim, rim * 0.12 if upright else rim
            a, b = (i, j) if block[i][1] >= block[j][1] else (j, i)
            im = tube(im, flat[a], flat[b], 2.6, 2.6, ends, 0.1)

    # Shards thrown out by the blast, bigger toward the edge
    for k in range(26):
        a = k * 2.39996 + rng.uniform(-0.2, 0.2)
        r = rng.uniform(0.3, 0.58)
        c = np.array((np.cos(a), np.sin(a)))
        p = middle + c * r * N
        if c[1] > 0.45:
            continue
        long, wide = N * rng.uniform(0.02, 0.05) * r * 2.4, N * rng.uniform(0.007, 0.013)
        tilt = a + rng.uniform(-0.5, 0.5)
        u, w = np.array((np.cos(tilt), np.sin(tilt))), np.array((-np.sin(tilt), np.cos(tilt)))
        lit = gradient(rng.uniform(0.25, 0.75)) * 1.25
        im += polygon([p + u * long, p + w * wide, p - u * long * 0.6]) * lit * 0.9
        im += polygon([p + u * long, p - w * wide, p - u * long * 0.6]) * lit * 0.45

    # The crystal: far rods first, so that near ones cross in front of them
    stand = spin((0, 1, 0), 14) @ spin((1, 0, 1), 54.7) @ spin((0, 1, 0), 0)
    rods = []
    for size, turned, width, halo in ((1.06, stand, 6.6, 0.3), (0.6, spin((0.3, 1, 0.1), 38) @ stand, 4.0, 0.26)):
        p = CORNERS * size @ turned.T
        at = (p @ (0.45, -0.8, -0.1) / size + 0.8) / 1.6  # white at the top left, deep color at the bottom right
        xy, near = project(p + heart)
        depth = (p @ CAMERA.T)[:, 2]
        for i, j in EDGES:
            z = (depth[i] + depth[j]) / 2
            dim = np.interp(z, (-0.55, 0.45), (0.3, 1))
            ends = [dim * gradient(0.22 + 0.78 * at[k]) + (1 - dim) * deep * 0.9 for k in (i, j)]  # far away is deep blue, not gray
            rods.append((z, xy[i], xy[j], width * near[i] ** 1.6, width * near[j] ** 1.6, ends, halo * dim))
    for _, *rod in sorted([r for r in rods if r[0] <= 0], key=lambda r: r[0]):
        im = tube(im, *rod)
    # Its heart is light, not a box
    star = np.exp(-(far / 0.035) ** 2) * 2.2 + 0.0011 / (np.abs(dx * dy) * 14 + 0.0011) * np.exp(-far / 0.075) * 1.3
    im += (0.55 + 0.45 * gradient(0.1)) * star[..., None]
    for _, *rod in sorted([r for r in rods if r[0] > 0], key=lambda r: r[0]):
        im = tube(im, *rod)

    # Bright things bleed light, then everything is fitted into the range of the screen
    bright = np.clip(im - 0.3, 0, 2.5)
    im = im + 0.2 * blur(bright, N * 0.012) + 0.35 * blur(bright, N * 0.05)
    im *= (1 - 0.35 * np.clip((np.hypot(x / N - 0.5, y / N - 0.5) - 0.42) / 0.28, 0, 1) ** 2)[..., None]
    im = np.where(im < 0.6, im, 0.6 + 0.4 * (1 - np.exp(-(im - 0.6) / 0.4)))
    im = im.reshape(SIZE, 4, SIZE, 4, 3).mean((1, 3)) ** (1 / 2.2)
    return Image.fromarray((im * 255).round().astype("uint8")).convert("RGBA")
