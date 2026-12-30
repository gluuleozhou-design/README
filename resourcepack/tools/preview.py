#!/usr/bin/env python3
"""Make preview/ from finished in-game runs: preview.py <pack run dir> <no-pack run dir>"""
import json
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from cryo import sounds  # noqa: E402

OUT = Path(__file__).resolve().parents[1] / "preview"


def shot(run, stage):
    if stage != "blast":
        return Image.open(Path(run) / f"{stage}.png").convert("RGB")
    # The blast lands a little earlier or later in each run: find it, then take the frame 0.2 s after
    start = json.loads((Path(run) / "stages.json").read_text())[stage]
    raw = subprocess.run(["ffmpeg", "-v", "error", "-ss", f"{start:.2f}", "-t", "1.8", "-i",
                          str(Path(run) / "video.mkv"), "-f", "image2pipe", "-c:v", "ppm", "-"],
                         capture_output=True, check=True).stdout
    w, h = map(int, raw.split(b"\n", 2)[1].split())
    head = raw.index(b"255\n") + 4
    frames = np.frombuffer(raw, "uint8").reshape(-1, head + w * h * 3)[:, head:].reshape(-1, h, w, 3)
    jump = [np.abs(b[::4, ::4].astype(int) - a[::4, ::4]).mean() for a, b in zip(frames, frames[1:])]
    first = next(i for i, j in enumerate(jump) if j > max(jump) * 0.5) + 1
    return Image.fromarray(frames[min(first + 3, len(frames) - 1)])


def compare(pack, plain):
    w, h, bar = 800, 450, 34
    rows = (("arena", "The fight"), ("anchors", "Anchors"), ("ores", "Stone and ores"), ("pop1", "Totem pop"),
            ("blast", "Crystal blast"), ("burning", "On fire"), ("floorfire", "Fire on the floor"),
            ("samples", "Blocks"), ("base", "More blocks"))
    im = Image.new("RGB", (w * 2 + 12, (h + bar) * len(rows)), (18, 17, 38))
    d = ImageDraw.Draw(im)
    font = ImageFont.load_default(20)
    for i, (n, label) in enumerate(rows):
        for k, (run, tag) in enumerate(((plain, "vanilla"), (pack, "Cryo"))):
            x, y = k * (w + 12), i * (h + bar)
            d.text((x + 10, y + 5), f"{label}: {tag}", fill=(225, 230, 255), font=font)
            im.paste(shot(run, n).resize((w, h), Image.LANCZOS), (x, y + bar))
    im.save(OUT / "before-after.png", optimize=True)


def demo():
    """As heard in game: pop, anchor charges, blasts, hits, a pearl, chimes, then a fast fight."""
    sr = sounds.SR
    out = np.zeros(int(23 * sr))
    made = sounds.recipes()

    def add(name, at, speed=1.0, gain=0.72):
        x = made[name] if speed == 1 else sounds.stretch(made[name], speed)
        i = int(at * sr)
        out[i:i + len(x)] += x[: len(out) - i] * gain

    rng = np.random.default_rng(1)
    pop, charge, blast, hit = "item/totem/use_totem", "block/respawn_anchor/charge", "random/explode", "entity/player/attack/"
    add(pop, 0.2)
    add(pop, 1.7)
    for i in range(3):
        add(f"{charge}{i + 1}", 3.2 + i * 1.3)
    for i in range(4):
        add(f"{blast}{i + 1}", 7.2 + i * 1.1, sounds.GAME_PITCH)
    for i, n in enumerate(("strong1", "crit1", "strong3", "crit2", "knockback1", "crit3")):
        add(hit + n, 11.8 + i * 0.5, gain=0.5)
    add("mob/endermen/portal", 14.9)
    add("random/break", 15.9)
    add("random/levelup", 16.6)
    for i in range(3):
        add("random/orb", 18.2 + i * 0.12, 0.9 + 0.05 * i, 0.3)
    for i in range(10):  # the fight: anchors and crystals back to back with two pops
        add(f"{blast}{i % 4 + 1}", 19.0 + i * 0.3, sounds.GAME_PITCH * rng.uniform(0.9, 1.1), 0.55)
        add(f"{hit}crit{i % 3 + 1}", 19.12 + i * 0.3, gain=0.3)
    add(f"{charge}2", 19.15, gain=0.5)
    add(pop, 20.0)
    add(pop, 21.6)
    out = np.tanh(out) * 0.95
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(sr), "-ac", "1", "-i", "-", "-b:a",
                    "192k", str(OUT / "sounds-demo.mp3")], input=out.astype("<f4").tobytes(), check=True)


if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    Image.open(Path(sys.argv[1]) / "arena.png").convert("RGB").save(OUT / "arena.png", optimize=True)
    compare(*sys.argv[1:3])
    demo()
