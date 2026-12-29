#!/usr/bin/env python3
"""Build both packs into dist/. Needs numpy, Pillow and ffmpeg."""
from pathlib import Path

from cryo import pack
from cryo.vanilla import VERSIONS

if __name__ == "__main__":
    for version in VERSIONS:
        out = pack.build(version, Path(__file__).parent / "dist")
        print(out, f"{out.stat().st_size / 1024:.0f} KB")
