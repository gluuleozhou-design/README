# Cryo

A clean, frosty crystal PvP resource pack for Minecraft Java **1.21.4** and **1.21.11**.

![Arena](preview/arena.png)

It comes in two colors with the same designs and sounds: **Cryo** (ice blue, above) and **Cryo Lavender** (soft purple).

![Lavender](preview/lavender.png)

## Install
1. Download the zip for your color and game version from [`dist/`](dist): `Cryo-…` or `Cryo-Lavender-…`, ending in `1.21.4` or `1.21.11`. Don't unzip it.
2. In Minecraft: Options > Resource Packs > Open Pack Folder, and drop the zip in.
3. Move Cryo to the right-hand side, at the top, then click Done.

## What it changes
The colors below are for the blue version. In Cryo Lavender, everything described as blue is lavender, and the world itself has a strong purple tint: stone, dirt and wood lean purple, and grass and leaves are fully lavender. Strong colors such as wool, ores and gems stay as they are. Swamps, badlands, cherry groves and dark forests mix in greens of their own that a resource pack cannot recolor, so grass there looks greener or duller.

- **Blocks:** every block in the game is covered, including chests, beds, shulker boxes, doors and signs. Each keeps its own color, a little richer, drawn flat and simple. Blue is only a hint on gray blocks, and strong in the thin lines between bricks and tiles. Glowstone glows icy blue. Low grass.
- **Crystals:** glowing wireframe with nothing inside, in a gradient from white ice to blue. The hotbar icon is the vanilla one in the same colors. Obsidian is near-black with a soft edge, crying obsidian has purple streaks.
- **Anchors:** dark slate with a slim rim and a faint engraving. The small V-shaped ring is black when empty and glows icy blue from the first charge.
- **Fire:** none on screen. On blocks it is a thin icy square outline. You notice you're burning from your hearts.
- **Particles:** no pop, blast or smoke particles (this also hides smoke from torches and the puff when mobs die). Potion swirls are small dots.
- **Items:** about 56% size in hand. The totem is the vanilla one in pale ice with its green eyes, and smaller. The enchantment shimmer is a soft steel blue instead of purple. Hotbar icons are unchanged in size. The pop animation is a small flash.
- **Sounds:** Minecraft's own recordings, rebuilt to be tighter and punchier. The twist is amethyst: it is tuned to one scale, and every big hit leaves a little crystal ring behind, so pops, blasts and charges blend.
  - Explosions: the vanilla boom without the long rumble, with a heavier slam and crystal shattering out of it. Crystals, anchors and TNT share one sound in the game.
  - Pop: the vanilla totem, deeper, with a real pop on the front and crystal notes rising out of it.
  - Anchor: vanilla's charge, but it clunks into place and sparkles upward. Running out and setting your spawn match it.
  - Sword hits, crits, pearls landing and gear breaking: vanilla, a touch deeper and harder. Crits have a glint of crystal.
  - XP, level up and the ding when your arrow hits a player: vanilla, doubled by crystal.

Tested in unmodified Minecraft. Shader packs (Iris) replace the game's lighting, so the tint and crystal glow may not show with one on.

## Change it
Each color version is a few lines in `cryo/themes.py`; add one there and `build.py` makes it. The blue in gray blocks is `COOL` in `cryo/palette.py`, and `COOLER` for stone and ores. The tint over the whole world is `TINT_AMOUNT` in `cryo/pack.py`. Sizes are in `cryo/models.py`. Sound recipes are in `cryo/sounds.py`, with pitch in `DEEPER` and `POP_PITCH`.

    pip install numpy pillow pytest        # also needs ffmpeg
    python3 build.py                       # writes dist/
    python3 -m pytest tests
    python3 tools/ingame.py 1.21.4 dist/Cryo-1.21.4.zip /tmp/run   # real-game check, needs Java 21 and Xvfb
