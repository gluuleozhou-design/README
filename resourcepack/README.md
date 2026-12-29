# Cryo

A clean, frosty crystal PvP resource pack for Minecraft Java **1.21.4** and **1.21.11**.

![Arena](preview/arena.png)

## Install
1. Download the zip for your version from [`dist/`](dist): `Cryo-1.21.4.zip` or `Cryo-1.21.11.zip`. Don't unzip it.
2. In Minecraft: Options > Resource Packs > Open Pack Folder, and drop the zip in.
3. Move Cryo to the right-hand side, at the top, then click Done.

## What it changes
- **Blocks:** every block keeps its own color with a small blue tint, drawn flat and simple with a faint straight grid. Grass, stone, cobblestone and ores are a bit bluer than the rest. Glowstone glows blue. Low grass.
- **Crystals:** glowing wireframe with nothing inside, in a gradient from ice to cyan to deep blue. The hotbar icon is the vanilla one in the same colors. Obsidian is near-black with a soft edge, crying obsidian has purple streaks.
- **Anchors:** detailed 16x16 pixel art in dark blue with a slim rim. The V-shaped ring is black when empty and lit from the first charge.
- **Fire:** none on screen. On blocks it is a thin light blue square outline. You notice you're burning from your hearts.
- **Particles:** no pop, blast or smoke particles (this also hides smoke from torches and the puff when mobs die). Potion swirls are small dots.
- **Items:** about 56% size in hand. The totem is the vanilla one in icy blue, and smaller. The enchantment shimmer is blue instead of purple. Hotbar icons are unchanged in size. The pop animation is a small flash.
- **Sounds:** short icy thump for explosions (crystals, anchors and TNT share one sound in the game). Pops are the vanilla sound, deeper, punchier and over in about half a second.

Tested in unmodified Minecraft. Shader packs (Iris) replace the game's lighting, so the tint and crystal glow may not show with one on.

## Change it
The strength of the blue tint is `AMOUNT` in `cryo/palette.py`, and `STRONG` for grass, stone and ores. Sizes are in `cryo/models.py`, and sound pitch is `DEEPER` and `POP_PITCH` in `cryo/sounds.py`.

    pip install numpy pillow pytest        # also needs ffmpeg
    python3 build.py                       # writes dist/
    python3 -m pytest tests
    python3 tools/ingame.py 1.21.4 dist/Cryo-1.21.4.zip /tmp/run   # real-game check, needs Java 21 and Xvfb
