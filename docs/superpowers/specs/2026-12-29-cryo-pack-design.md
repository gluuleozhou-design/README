# Cryo: crystal PvP resource pack

**Why:** read fights faster and make every pop and blast feel good. Made for one player, for 1.21.4 and 1.21.11.

**Status:** approved in conversation. After approval the color was set to a mix of light lavender and light blue,
and the Hybrid PvP pack was given as a style reference (anchors), with a brand-new crystal texture.

## Changes after the first build (these win over the goals below)
- Blocks keep their vanilla color with a small blue tint, instead of being recolored lavender and blue. Lighting tint is gentler too.
- Totem is the vanilla texture with a light frost, smaller in hand.
- Crystal lines are much thinner.
- Anchor is built on the obsidian block. Only the V-shaped ring shows charge: black when empty, lit from the first charge.
- Fire on blocks is a flat strip that reads as a thin square outline, as in the reference photo.
- Explosions are the same sound about 12% lower. Pop is the vanilla sound about four semitones lower with a punch on the front.

## Changes after the light haze (newest, these win over everything below)
- Lavender only: grass is white lavender (195, 186, 215), lighter and whiter than two rounds ago. Its models have no tint index, so it is
  the same in every biome. All other blocks and the trees stay as in the round before.
- Menu picture, both colors: a rendered 3D crystal bursting with light over obsidian (`cryo/icon.py`). 128 px, because the menu
  scales it without smoothing. The old lavender picture had a blue crystal by mistake.
- Tall grass and large fern had empty inventory icons in both colors. They show the lower half now.

## Changes after the purplish white world
- Lavender only: still too much tint, so the real colors come first again. Blocks get 20% purplish white (was 34%), biome greens 28%.
- Grass is green again. More lavender in it only makes gray, so its grid lines and grass tips carry the color instead.
  Those lines are about as bright as the grass: brighter ones turn into a visible grid.
- The models that made grass and leaves independent of the biome are gone again, they are not needed for green.

## Changes after the purple world
- Crystal: the core of the model is a third wire cube, 2 px lines instead of 3, gradient running the other way. Still nothing solid.
- Lavender only: full purple was far too much. Blocks are mixed about a third with purplish white instead (232, 225, 245).
  Dark blocks get less, strong colors almost none, and browns keep their warmth.
- Ground is (180, 171, 200): any lighter and it glares and hides the white crystal lines. Leaves are (160, 145, 196).
- Grass and tinted leaves use models without a tint index, so they no longer depend on biome colors or on greens in the game's code.

## Changes after the new sounds
- Anchor: the V is 6 px wide and 4 rows deep including its band (was 12 and 6). Two faint engraved chevrons and a few specks return
  on the face. Five close shades there, so it stays calm.
- Lavender only: the block tint is 3.8 times stronger and reaches browns and sand too, but fades out on strong colors.
- Lavender only: grass and leaves are purple. A light purple tint over green only makes gray, so 80% of the green goes.
  Spruce and birch have a green fixed in the game's code, so their textures make up for it. Leaf icons get matching colors.
- Known limit: swamp, badlands, cherry grove and dark forest greens are in the game's code and stay greener.

## Changes after the lavender version
- Anchor: flat faces, 2 px rim, smaller feet, five shades in all. Same V ring and swirl.
- Sounds start from the game's own recordings instead of synthesized bells and choir, and must stay recognizable: a test checks that
  each is closest to its own original. The twist is tuned amethyst, about 10 dB under the hit and in front only in the tail.
- Added sword hits, crits, pearl landing and gear breaking. Dull silence at the start of the recordings is cut, so they react faster.

## Second color: Cryo Lavender
- Same files, designs and sounds as the blue version, built by the same code (`cryo/themes.py`). Blue turns to lavender at the same
  brightness: the lean of gray blocks, the thin lines, anchor, crystal, totem, fire, glowstone, shimmer, sparks and the screen tint.
- Blocks that really are blue (wool, lapis, diamond, ice) stay blue. Obsidian and crying obsidian are the same in both.

## Changes after the fifth build (these win over everything below)
- Blocks stay as they are. Everything else follows the same idea: pale ice or dark slate surfaces, with blue as the accent. That covers the
  anchor, crystal and its icon, totem, fire, glowstone, shimmer and sparks, at roughly half to two thirds of their earlier blue.
- The totem keeps its green eyes.

## Changes after the fourth build (these win over the ones below them)
- Blue is controlled: colored blocks keep their own color and get richer, gray faces get only a hint, and the strong blue sits in the
  thin lines between bricks and tiles. The lighting tint is half as strong.
- Every block texture is covered. The ones people see most are drawn by code; the rest are the vanilla texture cut down to a few solid
  colors with small specks removed (`cryo/clean.py`). Block-breaking cracks stay vanilla.
- All sounds are rebuilt from a small set of instruments (`cryo/synth.py`) in G major pentatonic: glass bells, choir, sub bass, short hall.
  The hit always comes first and the chord stays under or behind it. The blast keeps the hit from the earlier builds.
- New anchor sounds (charge, deplete, set spawn) and matching XP, level-up and arrow-hit chimes. Sword hits stay vanilla.

## Changes after the third build (these win over the ones below them)
- Anchor, its sparks and fire are blue instead of purple. The anchor's rim is slimmer: 2 px on top, 3 px on the sides.
- Crystal lines are 3 px of 72 instead of 2, with one gradient running corner to corner through the cube.
- Crystal icon is the vanilla icon, pixel for pixel, in the crystal's colors.
- Glowstone is blue, not its vanilla color.

## Changes after the second build (these win over everything below them in time)
- Pop is about half a second instead of over two.
- Grass, stone, cobblestone, deepslate and ores get a stronger blue tint than other blocks.
- Crystals are blue lines only: no core inside, no white or violet. The enchantment shimmer is blue for the same reason.
- Anchor is 16x16 shaded pixel art like the reference, no longer smooth and high resolution.
- Totem has a strong blue tint, with the vanilla shapes and shading.
- In-game tests run in a normal generated world, not a flat one with a wall.

## Goals
- **Color:** a light lavender + light blue mix. The lighting itself is tinted so blocks, players and mobs share it.
- **Blocks:** very simple and flat. Grass, dirt, stone, deepslate, sand, netherrack, end stone, planks and similar. Grass tufts cut low.
- **PvP blocks:** obsidian near-black navy with a thin ice edge; bedrock paler; crying obsidian has cyan streaks;
  anchors follow the reference's style (dark violet body, glowing V trim, lit feet) so charged/uncharged reads instantly.
- **Crystal:** new white/cyan wireframe with a glowing core you can see through.
- **Fire:** none on screen, very low on blocks.
- **Particles:** no totem pop, no blast, no smoke or puffs in either build (1.21.11 adds them to explosions, and large smoke
  covers the screen while burning). Potion swirls become small dots, since a pop fills the view with them.
- **Items:** held items about 56% size, totems smaller. Hotbar icons stay full size. The on-screen pop totem becomes a small flash.
- **Sounds:** explosion is a tight thump plus icy crack, heard for under 0.5 s, four variations. Pop is a glass shatter into a rising chime.

## Non-goals
HUD/menu restyle, sky, armor, brightness boosts. A pack can't change hitbox boxes or give crystals a different sound from TNT/anchors.

## Anti-goals
- Crystal-placeable blocks that can be confused with crying obsidian.
- Missing textures or load warnings in either version.
- Reusing the reference pack's files: it credits other authors, so everything here is drawn from scratch.

## Approaches
1. **Generated from code, tint in the lighting (chosen):** one palette drives everything, and both versions stay in step.
2. Hand-edited textures per version: slow to keep the two in step, and players/mobs would stay untinted.
3. Edit the reference pack: quick, but it is other people's work and covers only 36 files.

## Constraints
- Pack format 46 (1.21.4) and 75 (1.21.11, uses `min_format`/`max_format`).
- Screen fire draws `block/fire_1`; the pop animation uses the item's `fixed` display. Crystals render cutout, so alpha is on/off. The entity shader draws the crystal unshaded, recognizing it by its unique texture size.
- The game plays explosions at about 0.7 pitch, so sounds are designed for how they sound at that speed. Mono, so direction is audible.
