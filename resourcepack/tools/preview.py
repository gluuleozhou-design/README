#!/usr/bin/env python3
"""Make preview/ from finished in-game runs: preview.py <pack run dir> <no-pack run dir>"""
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from cryo import sounds  # noqa: E402

OUT = Path(__file__).resolve().parents[1] / "preview"


def compare(pack, plain):
    w, h, bar = 800, 450, 34
    rows = (("burning", "On fire"), ("pop1", "Totem pop"), ("blast0", "Crystal blast"), ("floorfire", "Fire on the floor"), ("anchors", "Anchors"), ("samples", "Blocks"))
    im = Image.new("RGB", (w * 2 + 12, (h + bar) * len(rows)), (18, 17, 38))
    d = ImageDraw.Draw(im)
    font = ImageFont.load_default(20)
    for i, (n, label) in enumerate(rows):
        for k, (run, tag) in enumerate(((plain, "vanilla"), (pack, "Cryo"))):
            x, y = k * (w + 12), i * (h + bar)
            d.text((x + 10, y + 5), f"{label}: {tag}", fill=(225, 230, 255), font=font)
            im.paste(Image.open(Path(run) / f"{n}.png").convert("RGB").resize((w, h), Image.LANCZOS), (x, y + bar))
    im.save(OUT / "before-after.png", optimize=True)


def demo():
    """As heard in game: a pop, the four blasts, then a fast fight."""
    sr = sounds.SR
    out = np.zeros(int(12 * sr))

    def add(x, at, gain=0.75):
        i = int(at * sr)
        out[i:i + len(x)] += x[: len(out) - i] * gain

    rng = np.random.default_rng(1)
    pop, blasts = sounds.pop(), [sounds.explosion(i) for i in range(4)]
    add(pop, 0.2)
    for i in range(4):
        add(sounds.stretch(blasts[i], sounds.GAME_PITCH), 2.9 + i * 0.8)
    for i in range(10):
        add(sounds.stretch(blasts[i % 4], sounds.GAME_PITCH * rng.uniform(0.9, 1.1)), 6.6 + i * 0.24, 0.6)
    add(pop, 7.9)
    add(pop, 9.4)
    out = np.tanh(out) * 0.95
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(sr), "-ac", "1", "-i", "-", "-b:a",
                    "192k", str(OUT / "sounds-demo.mp3")], input=out.astype("<f4").tobytes(), check=True)


if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    Image.open(Path(sys.argv[1]) / "arena.png").convert("RGB").save(OUT / "arena.png", optimize=True)
    compare(*sys.argv[1:3])
    demo()
