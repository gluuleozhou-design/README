# Wraith

A PvP client for **Minecraft 1.21.4 (Fabric)**, marked by the lotus: life, death, rebirth
and beauty.

**The look.** The lotus is edge-lit: each petal is its theme colour, a little deeper down its middle,
with a bright rim, light pooling at its base and a hot point at its tip, and it changes colour with the
theme (Settings > Appearance > Logo colour can keep it Void purple instead). Each model wears its own
shade of that colour. Each time you open the menu the lotus plays its opening on its own, where the wordmark
goes: light gathers into a seed, a pod pops out and trembles, the petals burst open on springs with
light rays behind them, then a white flash, shockwaves and a scatter of loose petals. Then it fades
out and the big "Wraith" wordmark rises into its place (about 1.3 s in all); in the Emerald theme
the wordmark is set in gothic blackletter (UnifrakturMaguntia), in the menu and the
HUD watermark (it follows the theme you pick, fades included). At the same time three quick bars of light (a thick one between two thin ones,
flat and faint, their widths easing as they cross) sweep the window from the bottom-right corner
in under half a second (Settings > Animations > Opening shine / Logo bloom turn them off; Reduce
motion skips both). Modules, sections and pages have line icons: the same pictures drawn as
hollow outlines with round ends and a few detail lines (glints, a mace's triangles), in your theme
colour (Settings > Appearance > Icon style can switch back to filled two-tone pictures). Themes include Emerald, a deep
emerald green (it replaced Aurora; configs using Aurora switch to it). **Void is the default theme**
(a saved config keeps whichever theme it was saved with). Behind the menu, each theme has its own
backdrop, like the launcher's: Void a slow starfield whose brightest stars glint, with a shooting
star every few seconds; Blood Moon soft rising embers under a slowly breathing red moon, with mist along the floor; Emerald fireflies that drift and pulse;
Ice falling snow; the other themes the drifting motes. They follow Settings > Particles (on/off and
density).
Phase 1 is the shell: menu, HUD, settings, configs and animations. Every module is a
placeholder — toggling one changes its state and shows a notification, nothing more.

**Vanilla-possible, always.** Everything Wraith does is a press of one of your own keys, through
Minecraft's own keyboard and mouse handlers (key-sound mods hear it): taps for clicks and number
keys, real key-down and key-up for anything held (Safe Walk's sneak, Sprint, W-taps, eating, the
shield, mining webs). Limits that always apply: one number-key switch per tick; presses of the
same mouse button at least 30 ms apart and never more than 20 a second (your own clicks count);
camera turns no faster than a very fast hand (a 180 degree flick takes at least ~75 ms) and never
with a screen open; inventory clicks only with the inventory open and settled, no movement key held,
one per tick, with the cursor gliding there; reactions to a totem pop no quicker than 100 ms.

## Requirements

- JDK 21 (Gradle must run on 21 too; set IntelliJ's Gradle JVM to 21)
- IntelliJ IDEA (Community is fine) with the Minecraft Development plugin (optional)

## Open in IntelliJ

1. `File > Open` and pick this folder (the one with `build.gradle`).
2. Let Gradle sync. The first sync downloads Minecraft and mappings and takes a while.
3. Set the Gradle JVM to 21 if IntelliJ asks (`Settings > Build Tools > Gradle`).

## Run and build

```
./gradlew runClient     # launches Minecraft with Wraith
./gradlew build         # jar in build/libs/wraith-0.1.0.jar
```

On Windows use `gradlew.bat`. Drop the jar (plus Fabric API) into `.minecraft/mods`.

## Using it

- **Right Shift** opens the menu (rebindable in Settings > Keybinds).
- Left click a row to toggle, right click to expand its settings.
- Start typing anywhere (or Ctrl F) to search. Esc clears the search, then closes.
- Settings > HUD or the sidebar's *HUD editor* lets you drag, snap, resize (corner handle
  or scroll) and hide HUD elements.
- Configs live in `.minecraft/wraith/configs/` and autosave a few seconds after changes.
  Logs are prefixed with `[WRAITH]`.
- Interface sounds (Settings > Interface > Sound, with a volume): Wraith's own deep sound pack,
  synthesized for it and shared with the Wraith Launcher (`assets/wraith/sounds/ui`, 24 Ogg files;
  plus one for each model; generator in `tools/sounds/pack.py`), not vanilla's: a soft low wooden tap when the pointer moves
  onto anything clickable, a weighty "thock" with a sub-bass thump for buttons, a thock and a warm
  two-note tone up or down for switches, a thock and a short chord when a module switches on or
  off, a low airy swish between pages, small detents on sliders (pitched by the knob), lighter
  thocks when typing, a chime when a keybind is set, a swell and chime when the menu opens and a
  swish down when it closes, and four toast sounds (info, success, warning, error).
  Clicks, taps and keys have several takes, and every play has a hair of pitch spread, so repeats
  never sound machine-identical. The frequent ones are rate-limited so they never buzz.

## Models

Four personalities for the combat modules, picked from **Model** in the sidebar's bottom group (next
to Configs; it shows the active one). The picker puts the model's lotus in the middle with the four
models around it; choosing one blooms its lotus open. Every model wears your theme's colour, in its own
shade: Nexus as it is, Sentinel lighter, Revenant deeper, Oblivion the deepest.

All four read the same fight, every tick (`model/Mind.java`, fed by `model/Sense.java`):

- **The exchange**: damage and pops dealt and taken, fading over a few seconds, make a momentum
  between -1 (losing it) and 1 (winning it).
- **Each opponent, remembered**: how long they take to get a totem back in hand after a pop
  (measured from their equipment at every pop, so the double-pop chain lasts exactly as long as their
  re-totem gap), whether they spam-click (their hits are weak, so trading them is cheap), how many
  pops they've burnt, and whether they're running (backing off fast while behind).
- **What they could do to you right now**: loaded crystals and anchors near you, their weapon if it's
  charged, facing you and in reach, and Crystal Bot's read of the bases they could crystal you on.
- **The intent**: Survive, Regroup, Hold, Pressure, Punish (they're eating, standing still to
  re-totem, webbed, empty-handed), Chain (a pop just happened) or All in (a kill is on the table).
  Each model has its own thresholds (`model/Doctrine.java`); aggressive intents are held for a moment
  so the play doesn't flicker, and Survive always cuts in at once.

How each model plays it:

- **Nexus** (default): every module exactly as you set it. The read is shown (Diagnostics), nothing leans.
- **Sentinel**, defensive: regroups at half health and stays out until three quarters; sees danger
  sooner; Crystal Bot stands half a block further back, weighs cover nearly twice as much, holes up
  whenever it's careful and fights on from the hole, walks into sword reach for hit crystals only when
  they're open, places one crystal per immunity window, prefers safe anchors and keeps air places for
  finishing a chain, breaks the crystals they could use on it first; one blast from gone with no hole
  near, it pearls away (or Auto Retreat does, healing after). Sword Bot keeps more room, waits longer
  to hit select, never trades unless it's well ahead, S-taps sooner, backs out of combos with the
  shield up and throws knockback hits to make space. It goes for whoever threatens it first, eats only
  when nothing charged is on it, and re-totems in a hurry the moment it reads danger.
- **Revenant**, aggressive: built around double pops. It learns each opponent's re-totem speed and
  keeps the chain open for it (18 to 60 ticks); a pop inside the chain is worth 1.5x; air place double
  pops whenever it's pressing, spikes and air places weigh more, three crystals per window, smaller
  blasts count while pressing, a little closer in. It chases a runner straight away, trades a spam
  clicker, hits back when comboed, stays in for a kill with a totem to spare, and goes for whoever has
  popped the most.
- **Oblivion**, all in: always pressing; all in whenever they're at 12 or less and it's no lower (even
  through their totem), and it will spend its own totem for the kill (never without one in hand).
  Crystal Bot stands right on them, hit crystals weigh 1.4x, air places and pokes whenever, pearls in
  from 4.5 blocks when all in, closes in after four idle ticks, holes up only without a totem in hand.
  Sword Bot walks into trades from 80% of their health, crit-jumps every time it lines up, hop-strafes
  in while the sword charges, switches strafe sides two hits in three, sprint-jumps after anyone from
  4 blocks, and counter-hits when comboed. It goes for whoever is closest to dying, won't stop to eat
  or retreat while a kill is on unless it's critical.

The **Model** HUD element (above the hotbar) shows the model, what it's doing right now and a thin bar
for how the exchange is going; Crystal Bot and Sword Bot add the intent to their module-list suffix.

Numbers too: `model/Tuning.java` lists every setting a model scales, as a multiplier per model on your
own setting (shown next to the setting in the menu, e.g. `OBLIVION x0.70`); modules read them through
`NumberSetting.tuned()`, so your settings themselves are never rewritten. Every model stays inside
`vanilla-possible-rules`: click rate, flick pace, tracking speed, reaction minimums and vanilla's 1.5
block mace fall are capped the same for all of them, so Oblivion is as fast as the rules allow and
never faster.

The model is saved in `.minecraft/wraith/model.json` (shared by every config). The Wraith Launcher
writes the same file when you install or press Play, and the client reads it at start and each time
the menu opens. The mark changes with it: the menu's opening lotus, the HUD watermark and the logo
icon are Nexus's original flower, Sentinel's broad overlapping petals, Revenant's needle-pointed
blades, or Oblivion's crown of thorns (a tall centre spike, thorn petals and a wide outer sweep that
hooks up at the tips) (`render/Lotus.java`, one `Form` each; a petal's `curl` lets its tip hook;
`render/LotusGlow.java` draws them edge-lit).

**Model intro and effects** (Settings > Animations > Details):
- **Model intro** (First open / Every open / Off; First open by default): in about a second and a
  half, your model's lotus blooms big in the middle of a darkened screen with its own effects (Nexus
  gathers light rays, Sentinel's hexagons lock into a shield, Revenant's slashes cross, Oblivion
  charges lightning into the seed), collapses into a white-hot point, and explodes: a flash,
  shockwaves racing off the screen, a shell of sparks and the model's own debris (a storm of
  lightning, shattering hexagons, spinning blades, stars of light). The menu bursts out of the blast
  and the screen shakes. The charge and the explosion each have their own sound.
- **Model effects** (on by default): now and then your model's signature crosses the menu. Oblivion
  throws quick, quiet flashes of lightning, each somewhere new (along an edge, across a corner, a faint
  arc over the glass, or leaping out into the screen), sometimes two at once, each with a soft
  electric buzz. Sentinel sweeps a band of hexagons down, Revenant cuts a slash across a corner, and
  Nexus keeps the menu calm.
- In the model picker, the big lotus has its model's aura (motes, a hex ward, orbiting blades or
  quick flashes of lightning all the way round) and picking a model replays its intro there. Reduce motion turns off the menu intro
  and the menu effects. (`render/ModelFx.java`.)

Offline checks: `tools/ModelTest.java` (the read, the intents per model, re-totem learning, trades,
and what each doctrine changes in Crystal Bot's and Sword Bot's decisions).

## Themes

Wraith, Ice, Ghost, Void (default), Emerald, **Blood Moon** (since 1.9: soft crimson on neutral dark
charcoal, the normal script wordmark), Monochrome and **Gilded Obsidian**: polished
gold on volcanic glass, dressed like the launcher's. Its windows get warm light from the top-left over
obsidian (faint grain, glassy fracture lines, a cold sheen), a fine polished gold outline with a glint
running round it, a hairline inside it and the launcher's art-deco corner pieces (`render/Gilding.java`);
a Cinzel wordmark in gold with the gold "PVP CLIENT" and a gold rule with a diamond under it, a polished
gold tab, gold-framed module cards, and a few flakes of gold leaf drifting through the background.

## Combat modules

Combat is split into sections (click Combat in the sidebar to open them): Crystal, Sword,
Mace, UHC / SMP, Pot and Neth Pot. A module can appear in more than one section.

How everything behaves:
- Point-to-point aiming (anchors, webs, potions, clutches) moves like a hand: Fitts'-law timing,
  a minimum-jerk speed curve, a slightly curved path, occasional small overshoots with a
  correction, and a little landing noise. Clicks wait for the flick to land.
- Tracking (Trigger Bot, mace dives, Kill Aura) behaves like a damped spring with a slowly
  drifting aim point and a faint tremor, and relaxes once you're on the hitbox.
- All movement is whole mouse pixels at your sensitivity on top of your own mouse input.
- Every click-type packet goes out at the start of a tick, where vanilla sends your clicks.
- Changing world or switching servers on a proxy resets every module's targets.

Crystal:
- **Crystal Bot** fights the duel for you through your own mouse and keys, deciding again every
  tick with the camera already resting on the next thing it will click (the spot it's about to
  crystal, the crystal it's holding, or the target). Everything it decides on is worked out from
  the game's own rules, not guessed:
  - **Vanilla's damage maths**: every blast is scored with vanilla's exposure raycasts (its own
    sampling grid), distance falloff, difficulty, armour and toughness, Protection and Blast
    Protection, Resistance where it's visible, and a raised shield facing the blast (which stops
    it dead). Anchors are counted as gone when they go off (vanilla removes them first); a safe
    anchor's glowstone and obsidian that's about to go down are counted as there. The formulas
    live in `combat/BlastMath.java` and are checked offline against vanilla's numbers.
  - **Where everyone will be**: their server position moved on by their own motion (walking speed
    kept up, knockback eaten by friction), vanilla gravity, drag and block collisions, tick by
    tick. The knockback your blast or hit just gave them is added the moment you send it (it shows
    in their movement a round trip later). Their ender pearl in flight is followed to where it
    lands, so a crystal can be waiting there.
  - **Damage immunity, planned around**: a hit starts 10 ticks in which a weaker hit does nothing
    and a stronger one only its excess. Windows your hits start are counted from the tick they were
    sent and confirmed by the hurt flash a round trip later (a hit with no flash didn't start one,
    so no time is lost waiting); other people's windows are read off their flash and the blast that
    caused it. With "Immunity timing" (on by default) a loaded crystal is held with the crosshair
    on it and broken the first tick the window is over, anchors wait for that tick to go off, and
    inside a window a crystal only goes off when its excess is worth it and there's still time to
    load the next one. A tick of margin is added when your ping wobbles.
  - **Kills first, then pops, then double pops**: a blast that kills (no totem in their hands)
    beats everything, a pop is next. Right after they pop (1 health plus absorption, re-toteming)
    the next blast is lined up for the exact tick that pop's immunity ends: a held crystal, an
    anchor whose detonation waits for it, or an **air place** double pop. The air place opens with
    a sword hit, so their window is nearly empty: the first anchor goes off as late in it as leaves
    room for the second to go off the tick it ends, two ticks apart (too quick for anyone to
    re-totem in between), and both count in full. Without the hit, the second goes off one window
    after the first.
  - **Hit crystals, then crystal spikes**: the moment they're on the ground and out of immunity,
    the hit goes first, always with the sword: its number key and the attack in the same tick, back
    to crystals the next. The server still counts the attack damage of what you swapped from (none
    for a crystal) plus the sword's Sharpness, so the hit is light and the window it starts swallows
    almost none of the blast that follows. Their knock-up is simulated tick by tick (vanilla
    knockback, sprint knockback, their netherite's resistance, gravity, drag, blocks), and their body
    only starts moving on the server once their side has the knockback and answers (their round
    trip). For every base around them, the one under their feet included, it works out the first
    tick the crystal's column is clear of their body on the server: the crystal goes down exactly
    then, is broken the tick it shows up, clicked past their body as you'll see it, and lands inside
    the hit's window for nearly all of its damage. If that base turns out blocked when the moment
    comes (they flew differently, someone's in the way), it switches to the next best free base
    around where they'll be instead of giving up, and a combo crystal that's down is broken even
    when the numbers are tight, as long as it's not lethal to you. Two missed follow-ups in a row
    and it stops opening with hits for four seconds and crystals plainly; three plain sword hits in a
    row without a crystal and it steps back out to crystal distance for three seconds, so it never
    gets stuck just trading sword hits. Diagnostics shows the hit-crystal tally every few seconds
    (hits, crystals down, blown, the last reason a follow-up missed). A crystal already standing next to them is the
    quickest follow-up (broken the tick after the hit); obsidian goes down first when the best base
    needs it. Then the **crystal spike**: an anchor placed, charged and set off the tick the hit's
    window ends, started as late as still makes that tick. Then the next hit crystal the moment
    they're back on the ground: the chain keeps going with no standing about on obsidian.
  - **Safe anchors on real numbers**: the blast to you is worked out with the glowstone shield in
    place and without it; Auto shields the anchor when it saves you real damage.
  - **Game sense**: their armour (Blast Protection decides whether double taps or anchors and
    crystal spikes come first), holes (anchors, crystals on the surround), raised shields (blasts go behind
    them; an axe hit disables it, even inside their immunity), re-totem windows (no totem in hand,
    standing still, eating a golden apple or drinking), and how many totems they've burnt.
  - **Aggro and safety, read from the fight** ("Playstyle", Adaptive by default): they're low,
    re-toteming or just popped, it leans in (lower minimum damage, more self damage accepted,
    stands a little closer); you're low, have no totem in hand, few spares, or could die to the next
    blast, it holds back (stricter limits, stands further off) and steps into a nearby hole to fight
    from (Hole in). It never takes a blast that would kill you, and spends a totem of yours only on a
    kill. Your Min damage, Max self damage, Min ratio and Keep health are the middle of that range.
  - **Self defense**: right after you take a hit, your own immunity makes weaker blasts harmless for
    a few ticks; crystals near you that they could set off on you and that it covers get broken
    first. Its numbers are always taken on the safe side.
  - **Targets** ("Targeting": Smart): whoever dies fastest (health, how much a blast gets through
    their armour, totem in hand, holes, distance), staying on them unless someone is clearly easier
    for half a second.
  - Keeps the mouse on the target: it only clicks things within the "Focus cone" (65°) of them
    (a kill ignores it), prefers what's in front of them, and rests the crosshair on them between
    clicks. Aim points do two jobs: the point it clicks on the obsidian also hits the crystal that
    appears there within entity reach, and no aim ever goes through someone's body.
  - Reads the ground when it moves: never off a drop or into lava, out of every loaded crystal's or
    charged anchor's blast and away from bases they could crystal you on, on a steady strafe in
    sword reach. When another spot a few steps away lets your crystals do clearly more (they're up
    on a ledge, behind cover, or the bases near them can't be clicked from where you are), it walks
    there, stepping up a block when it has to, and moves on again as they move.
  - **Pearls, used a lot** (each throw worked out with vanilla's pearl physics, including your own
    movement as the server last heard it, and checked again the instant before it goes): back down
    beside them when a blast throws you up (a pearl landing also cancels the fall), in beside them
    when they're out of reach or up on a ledge or pillar, and chases when the blasts throw them far.
    It stands still while it aims a pearl. A pearl never comes down on them or above them, only
    beside them at crystal distance (in sword reach with hit crystals on, a little further when you're
    in danger), at their height or lower, on solid ground; and on landing it goes straight into a hit
    crystal and a spike (or an air place).
  - Never places a crystal it wouldn't break, breaks any crystal of its own that's left lying
    around, never puts a crystal right against you. Obsidian only goes on solid ground beside a
    target standing on it, two every three seconds at most. Totems are left to Auto Totem, escapes
    to Auto Retreat.
- **Auto Air Place**: one key (enable it and set its Key) for a double anchor: an anchor where you
  look, charged, then a double right click on it with the anchor in hand, two separate presses
  about 32 ms apart ("Click gap", 30-45 ms, a fast double click): the first pops it, the second
  lands on the anchor you still see, which the server has already blown up, so the new anchor goes
  straight into its spot. The new one is charged and popped right after (Instant, default), or
  just late enough to pop them twice (Double pop): read off the hurt flash of whoever is closest to
  the anchor and your ping, the second goes off the tick their damage immunity ends. When they're
  already inside a window (your hit just before), that's as little as two ticks after the first;
  otherwise it's one window later. Crystal Bot always runs it this way, timing both anchors. Nothing waits for a server answer, so it runs the same at any ping. It pauses
  while Auto Totem re-totems and carries on after, and Auto Totem refills your hotbar totem
  straight away around an air place even in "Save for double hand" (you popped with the anchor in
  hand, not the totem). A press is never dropped silently: if it can't start yet (a screen open,
  an anchor of yours still blowing, an item in use, Auto Totem busy) it starts the moment that
  clears, for up to 1.2 s, and if it can't start at all it says why. The first click goes out
  straight away below 60 ms ping.
- Anchor Macro, Safe Anchor (straight/diagonal shields; Extend), Auto Pearl Crystal, Crystal
  Macro (instant breaks, held-click placing, obsidian assist, anti-weakness, self-safety),
  Crystal Optimizer, Pop Counter, Auto Totem (Refill style "Save for double hand"), Hover Totem.

Sword: **Sword Bot**, Trigger Bot (calm target lock, swings the first tick someone is in normal
reach, **punish crits**, **hit select**, crits when you jump, attribute swaps when valid, extra
clicks at your CPS on 1.8 rules), **Auto Clicker**, **Auto Crit**, **Combo Tap**, **Jump Reset**
(only when someone actually hits you), Shield Stun, Kill Aura (blatant), Reach (blatant).

How the sword modules read a fight (shared, `combat/Duel.java`, `combat/SwordMath.java`):
- **Vanilla's numbers** (`SwordMath`, checked offline): attack charge ((ticks + 0.5) / (20 /
  attack speed): 12.5 ticks for a sword, 20 for an axe), walking and sprinting acceleration and
  friction (0.216 and 0.281 blocks a tick), jumps (0.42 up, 0.2 forward when sprinting), the crit
  window after a jump (ticks 7 to 11), and melee knockback: a plain hit throws someone about 3
  blocks before your next charge, a sprint hit about 5, out of reach.
- **Sprint as the server sees it**: a knockback hit turns your sprint off on the server, and the
  client only tells the server you sprint again when its own sprint goes off and back on (a W-tap).
  Wraith tracks exactly what the server believes, so crits only drop sprint when the server still
  thinks you're sprinting, and knockback hits know when a W-tap is needed.
- **Their swing**: when each player last swung, so how charged their weapon is (Haste and Mining
  Fatigue counted). Right after they swing they can't answer: that's the moment to step in.
- **Hits on you**: the exact tick someone hits you (hurt flash plus a swing in reach), and how
  many in a row (being comboed).
- **Damage immunity with ping**: their hurt flash reaches you a trip late and your hit reaches the
  server a trip late, so a hit counts once their hurt time is down to your round trip.
- **Punish crits** (Trigger Bot, Sword Bot): hit on the ground, you jump the same tick (a jump
  reset), and the crit goes out on the way down at any charge over 90%, never later than the tick
  before you land or they leave reach.

Sword Bot fights the whole duel with your mouse and movement keys:
- **Spacing**, planned every tick a second ahead with vanilla's acceleration and friction for both
  of you: in reach the very tick your sword is charged, and out of their reach (with room for how
  late their screen shows you) while theirs is charged and yours isn't. Charged first, it walks
  straight in.
- **Hit select**: both charged, face to face, it waits just outside their reach and hits the tick
  they step in.
- **Combos**: after a hit it reads where the knockback throws them and chases to be back in reach as
  the sword charges. Combos are kept with non-sprint hits and crits (holding sprint keeps the
  server's sprint off, so you stay fast): it opens with a non-sprint hit, jumps so the hit lands on
  the way down when the timing lines up, and never wastes a W-tap.
- **Knockback hits** when they're worth more (Style Adaptive): a W-tap a couple of ticks before
  the hit so the server sees you sprinting, to knock them off a ledge, into lava or the void, or to
  make room when they're comboing you and you're lower. Style Crits and Knockback force one or the
  other.
- **Taps** (Smart): S-tap after a hit when they could trade (charged and facing you), W-tap before
  a knockback hit, nothing during a crit combo.
- **Jump resets**: the tick a hit lands on the ground, a sprint jump straight at them (the jump's
  push towards them eats the knockback), then the punish crit on the way down. Being comboed, it
  strafes hard out of their crosshair and hits back the moment it can.
- Strafes out of their crosshair (away from their aim line), sprint jumps across gaps, edge checks
  so it never walks off drops.
- Shields: an axe swap takes a raised shield down; with a shield in your offhand it blocks while
  their weapon is charged and yours isn't (not against axes, never with the crosshair on a block).
- **1.8 rules** (Settings > Combat, or detected): no charge to wait for, so it clicks at your
  1.8 CPS (never over 20, presses at least 30 ms apart) with the real hit landing the tick their
  immunity ends, W-taps every hit for knockback combos (S-tap when they're facing you up close),
  and block-hits if you turn that on.
- Its module-list entry shows what it's doing: closing in, spacing, hit select, combo, crit jump,
  jump reset, punish, breaking combo.

**Auto Clicker** (built for 1.8 PvP, on a 1.8 server from this client): **Button** Left (default)
presses whatever your attack key is bound to, Right your use key (blocks, throwables), through
Minecraft's own mouse handler. It works like a finger: while you hold the button it plays whole
clicks on it (down for a moment, up, a gap, down again), so vanilla, keystroke displays and CPS
counters see every click go down and come up. Because the button really comes up between clicks,
holding it never triggers this client's half-second lockout after a swing at thin air (that only
lasts while the button stays down), so it clicks on air too, like on 1.8. With the crosshair on a
block it stops and holds the button so you can mine (**Break blocks**); while eating, drinking or
blocking (right click) it holds too. CPS min and max (up to 20), a pattern (Natural, Butterfly
pairs, Jitter, Steady), a base speed that drifts inside your range like a hand, burst and skip
chances, Hold button or Always (left click on its own only on someone), and for left click: only on
players and mobs, players only, weapon only, and 1.8 block hits. **Attack charge** is Ignore by
default (1.8 has none); Wait on 1.9+ or Always wait hold each click on someone for the charge.
Never more than 20 presses in any second or closer than 30 ms; your own clicks count. Its suffix
says what it's doing (CPS, "hold left", "mining", "no target"...).

**Silent Aim** (blatant, like Kill Aura): the server sees you aiming at your target while your camera
stays where you put it. The rotation in vanilla's own movement packet follows the target at the
speed you set, in mouse-pixel steps at your sensitivity, and eases back to your camera when there's
nobody to aim at; nothing extra is sent. **Hits follow it**: with your crosshair on thin air, your
attack click lands on the target it's aiming at. Range, FOV, speed, aim point, Always or While
attacking, through walls, and **Weapon only** (default: crystals, anchors, blocks and pearls always
go where your camera looks). It steps aside while another module turns your camera or a screen is
open. What the server sees doesn't match your screen, which rotation checks can spot.

**Jump Reset** sprints at whoever hit you on the jump tick (when they're in front and you're not
backing off) with your real forward and sprint keys, so the jump's push eats more knockback; never
off a ledge, and it steps aside while Sword Bot drives. **Combo Tap** Smart S-taps when they could
trade and W-taps otherwise. **Auto Crit** times the jump so its falling ticks meet your full charge
with them still in reach.

Mace: Auto Mace (only while you're really falling; attribute swap on every hit; multi-smash),
Stun Slam (axe swap the moment they're in reach, mace swap on the first tick after that lands),
Attribute Swap, Pearl Catch (only follows pearls thrown upwards).

UHC / SMP: Shield Stun in **Stun web** mode (axe disables the shield, a second axe hit knocks
them up, a cobweb goes where they land, aimed past their body so it actually places), Auto Web,
**Anti Web** (webbed: pour water on the web and scoop it back up, or cut it with your sword;
webbed and low: Auto Retreat pearls you out), Auto Gapple, Water Clutch.

Any mode: **Auto Retreat**: when you get low, the fighting modules stand down, you pearl away and
heal with gapples or potions, then the fighting resumes. A retreat that couldn't get you back up
tries again 1.5 s later. While anything is eating, drinking or throwing a potion, no other
module can switch your hotbar or swing.

**Auto Totem**: **Reaction** (on the module card) sets how long after a pop it starts, and
**Variation** how much that varies. Offhand gone and a totem in your totem slot: your totem
slot's number key and your offhand key in one tick, and back to your slot the next (no
inventory). Otherwise, and to refill the totem slot: your inventory key, the cursor onto a spare
totem, your offhand key (or the totem slot's number key), your inventory key again. Every click
in the inventory waits until it's open and settled, one per tick, with nothing moving or held.

Cart (new section): **Auto Insta Cart**: shoot a Flame bow at the ground close by and, while
the burning arrow is still in the air, a rail goes down where it will land and a TNT minecart
onto it (your rail and cart slots' number keys, right clicks); the arrow hits the cart and it
goes off at once. It knows the shot is meant for a cart from where the arrow will land (within
Range, on ground a rail fits), worked out from your draw and aim with vanilla's arrow physics the
moment you let go. Shoot from a few blocks away, or with a lighter draw, so the arrow is in the
air for the two ticks the rail and cart take. **Auto Xbow** (a safe anchor for carts): right
click the ground with a loaded crossbow (or press its key) and it lays a rail, puts a TNT
minecart on it, lights a fire (flint and steel or a fire charge) in the spot between you and the
cart (Safe Anchor's shield spot, straight or diagonal), then shoots the crossbow at the cart
through the fire: the arrow catches fire on the way and sets the cart off. The order is a
setting (rail-cart-fire, rail-fire-cart or fire-rail-cart). Both keep TNT minecarts and rails in
your hotbar: with none there, they move some in from your inventory (inventory key, cursor onto
the stack, the number key of your chosen slot or an empty one, inventory key).

Pot / Neth Pot: Auto Health Pot, Pot Refill, plus Auto Totem, Auto Gapple and Shield Stun.

## Staying clean against anticheats (Grim and co.)

**Wraith never builds or sends packets of its own.** Every action is a press of one of your
own keybinds, which Minecraft then handles exactly as if you had pressed it:
- switching items is your number keys; attacking and using are your attack and use keys, so
  vanilla's own crosshair decides what gets hit or clicked (Wraith only presses when that is the
  intended target, and only after the camera has really been moved there with mouse-accurate
  movement);
- your inventory is opened and closed with your inventory key, and items are moved inside it
  with your swap-hands and number keys while the cursor really hovers the slot;
- eating, drinking and sneaking are the same held keys you'd hold.
Whatever vanilla sends for those presses is what goes out, in vanilla's order. Every press is a
real click, not an instant flick: the key goes down and stays down a finger's moment (about 35 to
85 ms) before it comes up, so keystroke displays and CPS counters (CreamyKeys and the like) show
every click Wraith makes, from every module, held and released like yours. A key never stays down
into a tick where holding it would do more than the click (a held attack key over a block would
start mining), and a key pressed again while it's still down lifts first. There are no mid-air
placements, and no silent rotations except in Silent Aim, which is blatant by design (like Flight
and Kill Aura).

While any screen is open (Auto Totem's inventory included) nothing turns the camera, holds a
movement, jump, attack or use key, or queues a click: vanilla can't do any of those with a screen
open, and inventory checks look for exactly that. Clicks that vanilla would throw away (its own
attack cooldown right after a screen closes or after a swing at nothing, an item in use, a block
being mined) are never pressed, so a module never thinks a hit, break or placement went out
when it didn't, and it never switches slots for a click that can't happen.

With Cloak's **Vanilla-possible limits** on (default) it also stays within what a player can
physically do: one number-key switch per tick (a switch back waits for the next tick);
inventory clicks only once the inventory has been open a tick and you've stopped sprinting, one
per tick, and if the inventory closes early the run stops. While Auto Totem or Pot Refill is
working in an inventory it opened, your own clicks and keys there are held back for that moment.

Still flaggable by design: Kill Aura, Reach and Flight.


## Anchor macros

One macro runs at a time and there is no cooldown: spam right click and they chain. While a macro
has your hand on glowstone or an anchor, your own clicks never reach vanilla (they used to place
or charge things on their own mid-macro); they're kept as the next macro. Spamming on the anchor
that just went off air places the next one straight into its spot ("Stack while spamming", on by
default), charged and popped through the anchor you still see, so there's no gap between anchors
whatever your ping; with it off, the next macro waits for the server to clear the old one. If your
crosshair drifts between the click and the placement, any face that still puts the anchor in the
same cell is used. Safe Anchor: left and right within the chord window (140 ms), either first;
the glowstone goes in a cell between you and the anchor, and if it can't (no room, someone in the
way, no glowstone) the anchor simply goes off as a normal one instead of stalling. No new macro
starts while Auto Totem needs your inventory (a running one gets 200 ms to finish), so spamming
anchors can never lock re-toteming out. Anchors placed by Crystal Bot are set off with your
totem's usual hotbar slot and never show anchor warnings. The detonating click never gives up
silently: a stacked anchor that's between the server's updates (its cell looks empty for a tick)
is waited for, a charge that hasn't shown yet gets a moment and then a second charge, and if
the click still can't go out the warning says exactly why ("your crosshair is on Steve", "your
totem slot's number key didn't go in"); with someone standing in front of the anchor it turns to
a face nobody covers.

## Configs and hotkeys

Pressing "Create game-mode presets" again refreshes the presets Wraith made from your current
setup and the newest modules; configs you made yourself are never overwritten. Every setting change is saved
automatically within a few seconds (and on exit). Loading any
config starts modules and settings it doesn't mention from their defaults, so nothing carries
over from the config you had before.


In Settings > Configs, "Create game-mode presets" writes crystal, sword, mace, uhc, pot,
nethpot and cart configs from your current setup with only that mode's combat modules on. Give any
config a hotkey with its key chip: in game the key switches to that config, and pressing it
again switches back to the one you were using.

Player: **Auto Eat** (holds right click on food like you would), **Auto Tool** (best tool while mining).

Movement: **Sprint** (holds the sprint key, like toggle sprint), **Safe Walk** (presses the real
sneak key at edges), **Auto God Bridge**, **Flight** (blatant).

**Auto God Bridge** god bridges with your own keys in a god bridger's rhythm: a steady walk, a
steady camera (the yaw barely moves, the pitch gives a small nod per block) and one right click per
block the moment the next block's spot comes into view, in any of the eight directions, climbing
when you jump. The bridge goes the way you're walking when it starts (or the way your keys would
walk you): S alone goes straight back from the camera, S with D or A at 45 degrees goes along a
side (the classic look), and walking diagonally builds a diagonal bridge, a staircase of blocks
touching by their sides (the camera turns to look straight back along it, where a diagonal keeps
its rhythm). **Camera** keeps your angle (straight back or 45 degrees), or forces either. **Turning
is like Scaffold**: tap A or D while bridging and the bridge bends 45 degrees that way from where
you are; flick your camera round and it goes straight back from where you now look. Each block goes
onto the side of one that's there: a side only comes into view once your eyes are past it, and you
stand on a block until your middle is 0.3 past it. Each tick it works out where you'll be over
nothing in the next few ticks and the face the crosshair can land on from where your eyes will be
by then, keeping the camera within a few degrees of where it is (a bigger turn only when nothing
else gets a block down in time), and presses your use key the first tick the crosshair is on it;
a touch of strafe keeps you on the line. Checked offline against vanilla's movement over thousands
of blocks (straight at 0 and 45 degrees, diagonal, turning, climbing): no falls, a block every 4 to
5 ticks at walking speed, sneaking under 1% of the time, the camera moving about a degree a tick
(`tools/GodSim.java`). **Jump** while bridging and it climbs (Climb when you jump, on by default).
Safety sneak is the last resort, only when no block can go down in time. Hold your back key at an edge with
blocks to start (or set it to While enabled); it switches to full blocks in your hotbar and stops
when you let go, press W yourself, run out, turn the camera well away, or fall off. Checked offline
against vanilla's movement with a hand-paced camera (Rotator's own flick timing) and aim wobble:
about 4.2 blocks a second straight or diagonally, about 3.2 climbing with jump held, thousands of
blocks without a fall at aim speed 75 and up.

Render (client-side only, nothing is sent to the server):
- **ESP**: glow outline or boxes, out to a Range of up to 1024 blocks. Outlined mobs, items and
  crystals keep drawing past vanilla's ~64-block entity cutoff (players already draw far). It
  can only show what the server sends you: players within its tracking range, often 48-128
  blocks.
- **Block ESP**: containers, spawners, anchors, beds, ores in the colour of what they drop, and
  any block you pick by typing part of its name. Range up to 512 blocks sideways and a separate
  **Depth** (how far above and below you, the whole world height by default), optional tracers
  to the nearest finds, up to 10,000 outlines. Chunks are looked through a few milliseconds per
  tick, changed ones first (the server's block updates), nearest first, so big ranges don't
  stutter. Limited to loaded chunks (your render distance). Servers with anti-xray hide or fake
  ores in chunks you haven't been near.
- **Base Finder** finds bases, stashes, regears, placed spawners and valuable blocks in every
  chunk the server sends you, says what each one is, how sure it is, how likely it is to still be
  untouched and why, remembers them per server, and has Freelook go and capture each new one so
  you can check it yourself.
  - **Scans everything**: every chunk, every block from the bottom of the world (y -64) to the top,
    the moment it arrives and again whenever something in it changes. Each 16-block section's
    palette is checked first on the game thread (solid stone costs nothing); the block-by-block work
    runs on a background thread. It reads block entities too (a spawner's mob and what's around it,
    sign text, player-head owners, lit beacons) and entities (item frames and what's in them, armor
    stands, villagers, pets, end crystals, other players, floating stack counts over spawners).
  - **Covers everywhere you've been**: the chunks behind every find are saved to
    `wraith/basefinder/<server>/<dimension>.txt` and loaded next time. It can't see chunks the
    server never sends you: set your render distance to the server's maximum, and travel.
  - **Underground first**: every block knows how deep it is (the height map of the columns around
    it). Being well underground counts for a lot, and right down at bedrock level (y -48 and below,
    where people who don't want to be found build) counts the most; being near the open sky counts
    against, because everyone leaves things lying around up there. By default only big surface finds show (16+
    storage, valuables or placed spawners: **Surface finds**), and nothing within 500 blocks of
    the world's spawn (**Ignore near spawn**; 0 shows everything, e.g. in singleplayer).
  - **Doesn't flag litter**: blocks are grouped by how close they are (6 blocks across, 5 up or
    down; rooms up to 12 apart join up only if both have something to them), so a base's rooms come
    out as one find and stuff scattered over a busy area stays as many weak bits. A chest or two
    with a crafting table and some torches is a stop on the way, not a base; a lone ender chest is
    nothing. Storage and valuables count most (on a log scale), then sorts of furniture, lit
    furnaces, builds, farms, decorations, villagers. Anything nature makes where it is doesn't count:
    which blocks nature makes, and where, comes from Mojang's own 1.21.4 structure files (all 1,201)
    and the structures built in code, recognised by their signature blocks. Confidence never shows
    above 99%: from outside, nothing is certain.
  - **Spawners**: a dungeon's zombie, skeleton or spider (cobblestone floor, mossy cobblestone
    around), a mineshaft's cave spider, a stronghold's silverfish, a fortress's blaze, a bastion's
    magma cube are natural and never a base. Any other mob, spawners touching or three close
    together, a stack count floating over one, or a dungeon mob with nothing of a dungeon around it
    is a player's.
  - **Anti-xray**: every chunk packet lists all of the chunk's block entities, and anti-xray's fake
    chests and ender chests never are, so they're skipped; other blocks only count if they can be
    seen (fakes are only ever put where nothing can see them). A listed chest where the chunk shows
    stone is a real one anti-xray hid, counted as hidden storage.
  - **Raided bases are hidden** (**Raided bases**: Hide, or Show marked "raided"). Raiders blow
    bases up and take what they can carry, so a raided base is what's left: only blast-proof blocks
    standing (ender chests, enchanting tables, anvils, respawn anchors survive TNT and crystals)
    with little of the weak blocks a base is built from; rubble (player blocks scattered one by one,
    the walls between them blown out); furniture with the storage gone; TNT or loot lying about deep
    down; fire; a gloating sign. Shulker boxes, valuables and lots of storage still there count the
    other way: raiders take those first.
  - **What it finds**: Stash, Regear (shulker boxes of gear, often by an ender chest), Base,
    Spawner base, Valuables (netherite, diamond and emerald blocks, beacons, dragon eggs,
    conduits...), Trading hall, Farm, and (off by default) Small hideout, Portal, Natural spawner.
    Each one has its confidence, **ungriefed chance** (chests can't be looked into from outside,
    so it goes by what's left: shulker boxes, valuables, filled frames and plenty of storage push it
    up; furniture with no storage left, empty frames, fire or a gloating sign push it down), why it
    was flagged ("6 shulker boxes, 12 double chests", "38 blocks underground (y -40)", "in use: a lit
    furnace"...), spawner mobs, frames, heads, signs, who's been seen there, coordinates, distance,
    and "active now" when blocks there keep changing while you're far away.
  - **Amethyst and kelp clues**: amethyst and kelp only grow near a player (random ticks within
    about 128 blocks). Fresh geodes already have some buds, so Base Finder works out how far past
    that a geode has grown and estimates how long someone spent nearby (a growth step about every 34
    minutes per face; "4+ h" once it's all clusters); kelp grown past age 23 and full bee nests too.
  - **Checking a find**: with **Freelook capture** on, each new find is captured: when you're
    standing still with nobody within 48 blocks, Freelook's camera goes to the open spot inside it
    that sees the most of what gave it away, lit up so dark rooms show, takes a screenshot once it's
    drawn (with the box, label and outlined blocks) and comes straight back, a second or less. Any
    key or click cancels it. Screenshots go to `wraith/basefinder/captures/<server>/<dimension>/`
    with a link in chat. In Freelook, left and right click go through the finds; sneak + left click
    marks one as not a base (hidden from then on, remembered), sneak + right click confirms it and
    saves a screenshot.
  - Boxes through walls coloured by type, labels (constant size, through walls), optional tracers,
    outlines on the blocks that gave it away, a HUD list of the nearest finds (Base Finder in the
    HUD editor), a notification for each new find and a line in `wraith/bases.txt`. "Forget this
    world" wipes the memory for the server and dimension you're in. It only reads what the server
    sends; nothing is sent.
- **Freelook**: a free camera only you see, like spectator mode: fly through walls with your
  movement keys (jump up, sneak down, sprint for 2.5x), turn with your mouse. Your real player
  stands still where you left it and nothing is sent: it doesn't move or turn, and your attack
  and use clicks are held back while you fly. It snaps back to your player when you take damage.
  **X-ray** (on by default) hides every block except spawners, the blocks Base Finder counts
  (storage, shulker boxes, ender chests, beacons, valuable blocks, hoppers and redstone, signs,
  banners, concrete, lights, portals, farms), optional ores and any blocks you add, all fully lit and
  drawn on every side; water, lava and mobs go too, players, item frames, armor stands and
  storage carts stay. Turning X-ray on or off rebuilds the loaded chunks once (a short hitch).
  It only shows chunks the server has sent you, and it changes vanilla's chunk building, so it
  won't apply with Sodium installed.
  The server only sends chunks around your real player, so the camera can't load new ones.
  **Remember chunks** (on, and working all the time, flying or not) keeps every chunk your player
  has been near, as it was last seen, out to your render distance, instead of dropping it when
  the server lets go; Block ESP, Base Finder and Block Tracker see them too. Set your render
  distance above the server's view distance to remember more.
  **Tour finds** (on, with Base Finder on): while flying, left click jumps to Base Finder's next
  find (nearest first) and right click to the one before, with a notification of what it is;
  sneak + left click marks it as not a base, sneak + right click confirms it and saves a
  screenshot of your view. Base Finder's captures use the same camera for a moment while you
  stand still.
- **Block Tracker**: pick blocks (a spawner by default) and the closest one in your loaded
  chunks gets a line from your crosshair, an outline through walls, and a HUD readout (move it
  in the HUD editor) with an arrow that turns towards it as you look around, its distance,
  compass direction and how far above or below it is. While Freelook flies it measures from the
  camera, and Freelook's X-ray shows what you're tracking. It looks through your whole render
  distance and keeps up constantly: changed chunks the moment the server changes them, everything
  again every few seconds, and a tracked block that's been broken is skipped at once.
- **Tracers** (up to 1024 blocks), **Fullbright**, **Block Highlight**.

Menu: **Favourites** (middle-click any module to pin it to the top of the sidebar), **On now**
(everything you have switched on, across every tab), search that also finds modules by their
settings ("hit range", "keep in hotbar"), and **Reset to defaults** in any expanded module that
you've changed. Notifications has **Silence all** and a **Mute key**. Cloak's panic key turns
every module off and hides Wraith completely (no HUD, module list, notifications or menu) until
you press it again.

Client: **Wraith Tag** (off by default: puts the Wraith mark next to other Wraith users in the
tab list and lets them see you, by flicking your left trouser layer for one second every 15
seconds through the normal skin settings; a server or anyone who learns the rhythm can notice it
too), **Diagnostics** (turn on near another player: says which keybinds Wraith needs are
unbound or shared with another binding, what is holding the fighting modules back, why players
aren't being targeted, the server's combat rules, what Trigger Bot is waiting for, and whether
the server is actually counting your hits),
**Cloak** (on by default: vanilla client brand, silent toggles, panic key).

Wraith ships no language files and registers no vanilla keybinds or network channels, so the
usual "translation key" and channel probes that servers use to spot mods find nothing of
Wraith's.

### Your keybinds

Everything Wraith does goes through your own vanilla keybinds, whatever you've set them to
(keyboard keys or mouse buttons): attack, use, inventory, swap hands, number keys, movement,
jump, sneak and sprint.
- Every press (number keys, attack, use, offhand, inventory, Escape) is a real press and release
  of your key or mouse button, sent through Minecraft's own keyboard and mouse handlers, the
  same place a press from your keyboard arrives. Vanilla handles it from there, and anything
  else listening to your input sees it too: key-sound mods like CreamyKeys click for every anchor
  step, input displays light up. Held keys (walking, eating, the shield) still hold your keybind.
- When an anchor trigger or Attribute Swap takes over your own click, the click still goes
  through Minecraft's handler (so it's heard too); only vanilla's queued press is taken back.
- A right click only ever goes out with the right item in hand: if a number key didn't go in
  (unbound, or another one already went in that tick), the click waits instead of placing or
  charging with whatever you were holding. The same goes for eating, gapples and mace swaps.
- Anchor Macro and Safe Anchor show their sequence in your keys in the module list ("1 › 2 › 4":
  anchor, glowstone, totem), and a notification spells it out when your hotbar or keybinds
  change it: "On 4, Right Button: 1 Right Button (anchor) → 2 Right Button (charge) → 4 Right
  Button (blow up)". The macro runs exactly that sequence. Auto Totem's is shown the same way.
- (CreamyKeys only plays a sound at the very end of Minecraft's key handler, and an open
  inventory uses the key before that point, so it stays silent for keys pressed in your
  inventory, your own included.)
- It reads them when the game starts and again the moment you change one (vanilla tells it when
  a binding changes or options are saved; it re-checks every second too). It tells you which new
  keys it picked up, and which ones aren't bound (it can't press those for you).
- A press goes to the binding itself, so it can't land on another binding that shares the key.
- Anchor macros, safe anchor chords and Attribute Swap watch your attack and use keys, not the
  left and right mouse buttons, so they work if you've rebound those (even to keyboard keys), and
  a mouse button that isn't your attack or use key is left alone.
- "Is the player holding this key?" checks understand mouse buttons and every keyboard key, so a
  bot letting go of a key never drops one you're really holding.
- Number keys: one switch per tick (vanilla handles every number key before any click in a tick,
  ending on the highest, so more could never line up), never over a number key you pressed
  yourself that tick. The new slot is visible to the rest of the tick straight away, and if the
  press is ever dropped before vanilla handles it (an inventory opening first), the slot goes
  straight back: the slot always matches what your key really did.
- Your hotbar and inventory are read fresh every time a module looks (no saved copy that can go
  stale). Modules that remember a slot between ticks check it still holds the right item before
  using it, and find it again if you've moved it.
- Diagnostics lists the keys Wraith will press when you turn it on.

### When the fighting modules seem to do nothing on a server

- **1.8-combat servers** (lots of PvP servers, real 1.8 behind ViaVersion or a combat plugin):
  no attack cooldown, and sword blocking only halves a hit. Settings > Combat > **Combat rules**
  (Auto by default) works this out: a huge attack speed (cooldown turned off), or ViaVersion's
  shield appearing exactly while someone sword-blocks, means 1.8; anyone holding something in
  their offhand means 1.9+. With 1.8 rules the fighting modules stop waiting for a charge the
  server doesn't use, swing into blocking players, and don't drop sprint for crits (1.8 crits
  don't need it). Set it by hand if Auto guesses wrong.
- **Rank teams**: a scoreboard team holding most of the server is treated as a name-colour team,
  not teammates, so everyone on it stays targetable.
- **Custom weapons**: items with attack damage added (servers often make weapons from paper or
  sticks) count as weapons; tools never do.
- Trigger Bot's **Show status** puts what it's waiting for in the module list ("out of reach
  (3.4)", "charging 72%", "crosshair on Armor Stand", "combo timing", "hit"). Diagnostics also
  says when the server isn't counting your hits (no hurt flash): PvP is off there, it's a safe
  zone, or the server is rejecting them. Wraith can't change that.

**Reach**: entity reach goes up to 6 blocks and block reach (new) up to 5.5. Those are the
vanilla server's own limits (your reach plus its allowance): hits and clicks from further away
are thrown away by the server itself, so more would only mean swings that never count.

Items must be in your hotbar. Blatant modules (Kill Aura, Reach, Flight) are detectable by
design; everything else is built to look like normal play, but no client is undetectable.

## Layout

```
dev.wraith
├── WraithClient          entry point, owns every system
├── combat/               AnchorController, Rotator (camera aim), ServerRotation (silent aim),
│                         Combat, TargetFilter, Interact, InvUtil
├── animation/            Ease, Animation (timed), Smooth (critically damped follow)
├── config/               ClientSettings (menu settings), ConfigManager, ConfigSerializer
├── font/                 bundled TTF fonts rendered through vanilla's text pipeline
├── gui/                  ClickGui, HudEditorScreen, WraithScreen base, IceCrystals
│   ├── page/             ModulesPage, SettingsPage and its tab blocks
│   ├── setting/          one row type per setting type, picked automatically
│   └── widget/           FeatureRow, ToggleSwitch, Slider, TextField, Button, TabBar…
├── hud/                  HudManager, HudElement and the built-in elements
├── keybind/              Keybind, KeybindManager
├── mixin/                key/mouse hooks and font accessors
├── module/               Module, Category, ModuleManager, impl/<category>/…
├── notification/         toasts
├── render/               Render2D (anti-aliased shapes), icons and glyphs, the lotus, the shine, glow, particles,
│                         ThemeAmbience (the menu's themed backdrop)
├── setting/              Boolean, Number, Mode, Enum, Color, Keybind settings
└── theme/                themes and shared radii
```

## Adding things

**A module** — create a class in `module/impl/<category>/`, then register it in
`ModuleManager`'s constructor:

```java
public final class Reach extends Module {
    private final NumberSetting distance = add(new NumberSetting("Distance", "Extra reach in blocks", 3.0, 3.0, 6.0, 0.1));

    public Reach() {
        super("Reach", "Extends how far you can hit", Category.COMBAT);
        icon(Icon.TARGET);
        inline(distance);   // optional: shows the slider directly on the row
    }

    @Override protected void onEnable() { }
    @Override protected void onDisable() { }
    @Override protected void onTick() { }
}
```

Settings get their controls, saving and search automatically. Use
`setting.visibleWhen(() -> …)` to show one only when another has a certain value.

**A theme** — add an entry in `theme/Themes.java`.
**A HUD element** — extend `HudElement`, then add it in `HudManager`.
**An icon** — add a name to `render/Icon`, then either a filled picture in `render/Glyphs`
(16×16 grid, built with `ShapeBuilder`: paths, rounded polygons, `split` for the two-tone light)
or strokes in `IconRenderer` for small controls.

## Lunar Client and other launchers

Wraith runs on Lunar Client's Fabric add-on (1.21.4), with a few differences:
- Lunar opens its own mod menu with Right Shift, so on Lunar Wraith's menu is on **Right Ctrl**
  (a toast says so when you join; change it in Wraith like any keybind).
- Lunar ships Sodium and its own mods, and has already changed some of Minecraft's code by the time
  Wraith's hooks go in. Wraith never relies on one route only: if its per-frame hook can't run it
  runs every frame from the HUD instead, and if its key hook never sees a key (another client took
  it first) the keybind is read straight from the keyboard. Freelook's X-ray and Block ESP's chunk
  tinting don't apply with Sodium.
- 30 seconds after you join, `wraith/compat.txt` lists which of Wraith's hooks run on your launcher
  (frame, keys, mouse, movement packet, world and HUD rendering, and how often the backups were
  used). If something doesn't work on a launcher, that file shows where.

Feather and other Fabric launchers load it like any Fabric mod.

## Notes

- The code was written against Yarn 1.21.4 mappings. If Gradle reports a mismatch after
  changing versions, adjust `gradle.properties`.
- Fonts (Michroma, Poppins, Space Mono, Great Vibes, UnifrakturMaguntia) are under the SIL Open Font License; see `licenses/`.
