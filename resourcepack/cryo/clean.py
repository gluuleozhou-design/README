"""Simplifies a vanilla texture: same shapes and size, but a few solid colors instead of noise."""
import io
from functools import lru_cache

import numpy as np
from PIL import Image

from .palette import COOL, from_lab, grade, lab

AROUND = [(dy, dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1) if dy or dx]


def clusters(colors, weights, count, apart):
    """Groups similar colors. Starts from the most common one and keeps adding whatever is least like the rest."""
    centers = [colors[weights.argmax()]]
    while len(centers) < min(count, len(colors)):
        far = np.min([((colors - c) ** 2).sum(1) for c in centers], 0)
        if far.max() < apart ** 2:
            break
        centers.append(colors[(far * np.sqrt(weights)).argmax()])
    centers = np.array(centers)
    for _ in range(12):
        near = ((colors[:, None] - centers[None]) ** 2).sum(2).argmin(1)
        centers = np.array([np.average(colors[near == i], axis=0, weights=weights[near == i]) if (near == i).any()
                            else c for i, c in enumerate(centers)])
    return near, centers


def patches(label, solid):
    """Connected areas of one color, as lists of (y, x)."""
    h, w = label.shape
    seen = ~solid
    for y0, x0 in zip(*np.nonzero(solid)):
        if seen[y0, x0]:
            continue
        seen[y0, x0] = True
        area, i = [(y0, x0)], 0
        while i < len(area):
            y, x = area[i]
            i += 1
            for q, r in ((y - 1, x), (y + 1, x), (y, x - 1), (y, x + 1)):
                if 0 <= q < h and 0 <= r < w and not seen[q, r] and label[q, r] == label[y0, x0]:
                    seen[q, r] = True
                    area.append((q, r))
        yield area


def despeckle(label, centers, solid, strength):
    """Small patches take the color around them. The bigger the contrast, the smaller a patch may be and still stay,
    so eyes, buttons and sparks survive while grain disappears."""
    h, w = label.shape
    label = label.copy()
    for _ in range(3):
        changed = False
        for area in sorted(patches(label, solid), key=len):
            if len(area) > 14:
                break
            own = label[area[0]]
            votes = {}
            for y, x in area:
                for dy, dx in AROUND:
                    q, r = y + dy, x + dx
                    if 0 <= q < h and 0 <= r < w and solid[q, r] and label[q, r] != own:
                        votes[label[q, r]] = votes.get(label[q, r], 0) + (1 if dy and dx else 2)
            if not votes:
                continue
            best = max(votes, key=votes.get)
            if np.linalg.norm(centers[own] - centers[best]) < strength * (
                    0.17 if len(area) < 3 else 0.12 if len(area) < 7 else 0.075):
                for y, x in area:
                    label[y, x] = best
                changed = True
        if not changed:
            break
    return label


@lru_cache(maxsize=4096)
def simplify_file(png, theme, *args):
    """The same for the bytes of a file. Most textures are identical in every game version, so results are kept, by theme."""
    return simplify(Image.open(io.BytesIO(png)), *args)


def simplify(im, colors=6, apart=0.05, strength=1.0, cool=COOL):
    """colors: how many at most. apart: how different they have to be. strength: how much small detail goes."""
    a = np.asarray(im.convert("RGBA"))
    solid = a[..., 3] > 0
    if not solid.any():
        return im
    pal, index, n = np.unique(a[solid][:, :3], axis=0, return_inverse=True, return_counts=True)
    near, centers = clusters(lab(pal), n.astype(float), colors, apart)
    label = np.zeros(solid.shape, int)
    label[solid] = near[index.ravel()]
    # Animated textures are strips of square frames; each is cleaned on its own.
    size = a.shape[1]
    step = size if a.shape[0] % size == 0 else a.shape[0]
    label = np.concatenate([despeckle(label[y:y + step], centers, solid[y:y + step], strength)
                            for y in range(0, a.shape[0], step)])
    out = np.dstack([grade(from_lab(centers), cool)[label], a[..., 3]]).round().clip(0, 255).astype("uint8")
    out[~solid] = 0
    return Image.fromarray(out, "RGBA")
