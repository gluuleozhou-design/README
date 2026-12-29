# Cryo

A crystal PvP resource pack in light lavender and light blue, for Minecraft Java **1.21.4** and **1.21.11**.

![Arena](preview/arena.png)

## Install
1. Download the zip for your version from [`dist/`](dist): `Cryo-1.21.4.zip` or `Cryo-1.21.11.zip`. Don't unzip it.
2. In Minecraft: Options > Resource Packs > Open Pack Folder, and drop the zip in.
3. Move Cryo to the right-hand side, at the top, then click Done.

## What it changes
- **Look:** flat, simple blocks; lavender-blue lighting on blocks, players and mobs at vanilla brightness; low grass.
- **Crystals:** glowing see-through wireframe. Obsidian is near-black with an ice edge, crying obsidian has cyan streaks.
- **Anchors:** dark when empty, lit when charged, one square per charge.
- **Fire:** none on screen, low on blocks. You notice you're burning from your hearts.
- **Particles:** no pop, blast or smoke particles (this also hides smoke from torches and the puff when mobs die). Potion swirls are small dots.
- **Items:** about 56% size in hand, totems smaller. Hotbar icons are unchanged in size. The pop animation is a small flash.
- **Sounds:** short icy thump for explosions (crystals, anchors and TNT share one sound in the game), glass shatter and rising chime for pops.

Tested in unmodified Minecraft. Shader packs (Iris) replace the game's lighting, so the tint and crystal glow may not show with one on.

## Change it
Colors live in `cryo/palette.py` and the `HERO` table in `cryo/blocks.py`, sizes in `cryo/models.py`, sounds in `cryo/sounds.py`.

    pip install numpy pillow pytest        # also needs ffmpeg
    python3 build.py                       # writes dist/
    python3 -m pytest tests
    python3 tools/ingame.py 1.21.4 dist/Cryo-1.21.4.zip /tmp/run   # real-game check, needs Java 21 and Xvfb
