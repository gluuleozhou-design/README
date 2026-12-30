#!/usr/bin/env python3
"""Build all four packs into dist/: two colors for two game versions. Needs numpy, Pillow and ffmpeg."""
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from cryo import pack
from cryo.themes import THEMES
from cryo.vanilla import VERSIONS

if __name__ == "__main__":
    with ProcessPoolExecutor(4) as pool:
        jobs = [pool.submit(pack.build, v, Path(__file__).parent / "dist", t) for t in THEMES for v in VERSIONS]
        for out in (j.result() for j in jobs):
            print(out, f"{out.stat().st_size / 1024:.0f} KB")
