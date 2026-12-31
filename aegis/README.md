# AEGIS AntiCheat

Detection-only anticheat for **Paper 1.21.4**. AEGIS watches every player, and when something is physically or technically
impossible in vanilla Minecraft it tells your staff in chat **who, what, and exactly why**. It never kicks, bans, cancels
or sets anyone back.

```
[AEGIS] Tester2 flagged for Reach (Combat)
Reason: Attacked Cow from 3.91 blocks away, outside the permitted interaction range of 3.00 blocks.
Ping: 0ms | TPS: 20.0 | VL: 4
Data: closest of all positions the attacker could have seen | target rewound 0 ticks
State: on grass_block, attack
```

## Installation

1. Use a **Paper 1.21.4** server with Java 21.
2. Put `AEGIS.jar` into the server's `plugins` folder. The finished jar is [`dist/AEGIS.jar`](dist/AEGIS.jar).
3. Restart the server.

That is all. The first start creates `plugins/AEGIS/config.yml` and `checks.yml`, registers all checks and begins
monitoring. No database, account, web panel, API key or other plugin is involved. Operators see alerts right away.

To remove AEGIS, delete the jar and restart. It stores nothing outside `plugins/AEGIS`.

## Commands and permissions

| Command | What it does | Permission |
|---|---|---|
| `/aegis` | Status: checks, players, flags since startup, measured cost, TPS | `aegis.command` |
| `/aegis alerts` | Switches your own alerts off or on; they are on again when you rejoin | `aegis.alerts` |
| `/aegis info <player>` | Client brand, ping, violation levels and the last 10 flags | `aegis.command` |
| `/aegis checks` | Every check with its state and description | `aegis.command` |
| `/aegis reload` | Reads both configuration files again | `aegis.admin` |

All permissions default to operators. `aegis.admin` includes the other two.

## How a flag comes about

1. A check compares one **client tick** with what vanilla allows for that player at that moment.
2. What cannot be explained is added to the check's **evidence**, which fades over time.
3. When the evidence reaches the check's limit, AEGIS raises **one flag**, the violation level (VL) goes up by one and the
   evidence starts again from zero.
4. The VL drops by one for every `vl-decay-seconds` without a new flag.

Every flag is shown. There is no hidden mode, no merging and no cooldown. Each one stands for a full new set of
observations. Flags are also written to `plugins/AEGIS/logs/flags-<date>.log` and to the console; both can be switched off
in `config.yml`.

## Tuning

Everything lives in `checks.yml`, one section per check, applied with `/aegis reload`:

| Setting | Effect |
|---|---|
| `enabled` | `false` switches the check off |
| `evidence` | Lower: flags sooner. Higher: needs more proof |
| `evidence-decay` | How quickly evidence is forgotten, per client tick |
| `vl-decay-seconds` | How quickly the violation level falls |

Some checks have more settings, each explained by a comment in the file. A value that cannot be used is named in the
console and replaced by its default. If a file is not valid YAML, the previous settings stay in force.

## Checks

32 checks. "Leaves alone" lists the legitimate situations that look similar and are taken into account.

### Movement

| Name (`id`) | Detects | Leaves alone |
|---|---|---|
| Speed (`speed`) | Horizontal movement beyond momentum + input + jump boost + server velocity | Ice, soul sand, speed effects and attributes, soul speed, depth strider, knockback, explosions, crowds, being pushed out of blocks |
| Fly (`fly`) | Rising, hovering, gliding or jumping again with nothing underneath | Slime, beds, levitation, slow falling, liquids, ladders, webs, honey, elytra, pistons, chunks still loading |
| AirMovement (`air-control`) | Changing direction in mid-air faster than air control allows | Walls, attacking, knockback, crowds |
| Acceleration (`acceleration`) | Starting, stopping or turning on the ground faster than input and friction allow | Walls, attacking, sneaking at edges, mixed ground |
| FastFall (`fast-fall`) | Falling faster than gravity pulls | Head bumps, downward knockback, end of slow falling |
| InvalidJump (`jump`) | Take-offs higher or lower than this player's real jump | Jump boost, attributes, honey, low ceilings, slabs |
| Step (`step`) | Climbing more than the step height in one tick | Slabs, stairs, step height attribute, blocks appearing underneath |
| NoFall (`nofall`) | Claiming to stand on the ground while nothing is there | Block edges, blocks just broken or refused, boats, shulkers and shulker boxes, pistons |
| InvalidSprint (`sprint`) | Sprinting backwards, sideways or without input | Swimming, riding |

### Combat

| Name (`id`) | Detects | Leaves alone |
|---|---|---|
| Reach (`reach`) | Attacks from beyond the interaction range | Ping: the target is rewound to every position the attacker may have seen; range attributes, creative, sneaking |
| KillAura Off-Target (`killaura-off-target`) | Attacks while the crosshair misses the hitbox | Fast targets seen late, flicks within a tick |
| KillAura Multi-Target (`killaura-multi-target`) | Several entities attacked in one client tick | Sweeping attacks, packets bunched by lag |
| KillAura Through-Wall (`killaura-through-wall`) | Attacks with a solid block on the crosshair line | Corners, blocks just placed or broken |
| KillAura No-Swing (`killaura-no-swing`) | Attacks without the arm swing vanilla always sends | Spectators |
| KillAura Item-Use (`killaura-item-use`) | Attacks while eating, blocking or drawing a bow | A use that just ended |
| Aim Snap-Back (`aim-snap`) | Turning to a target for one attack and straight back | Flicks, spins, teleports |
| Aim Unnatural-Step (`aim-step`) | View changes in combat that fit no mouse sensitivity | Every sensitivity from 0 to 100% |
| AutoClicker Rhythm (`autoclicker-rhythm`) | 40 attacks at a practically perfect pace | Steady human clicking |
| AutoClicker Rate (`autoclicker-rate`) | More than 22 attacks per second for three seconds | Short bursts, lag |
| AttackTiming (`attack-timing`) | 12 attacks in a row on the exact tick the weapon recharges (triggerbot) | Good human timing, which scatters |

### Player interaction

| Name (`id`) | Detects | Leaves alone |
|---|---|---|
| BlockReach (`block-reach`) | Clicking or digging blocks beyond the interaction range | Range attributes, creative, moving away while digging |
| BlockInteract Off-Crosshair (`block-aim`) | Clicking a point the crosshair is not on (scaffold, nuker) | Quick turns, sneaking, odd block shapes |
| BlockInteract Hidden-Face (`block-face`) | Clicking a block face that cannot be seen from there | Eyes inside a block, stairs, hoppers |
| FastBreak (`fast-break`) | Breaking blocks faster than tool, effects and position allow | Haste, efficiency, tool changes, instant-break blocks |
| InventoryMove (`inventory-move`) | Clicking inventory slots while holding movement keys | Sliding on after opening the inventory |
| InvalidAction Container-Open (`container-action`) | Attacking, digging or placing while a container screen is open | The moment a screen opens or closes |
| InvalidAction Attack-And-Block (`action-sequence`) | Attacking an entity and starting on a block in the same tick | Quickly alternating between both |

### Packets

| Name (`id`) | Detects | Leaves alone |
|---|---|---|
| Timer (`timer`) | Running the game more than about 1% too fast | Lag spikes, freezes and catching up, `/tick rate` |
| BadPackets Extra-Movement (`multi-move`) | More than one movement packet in a client tick | Teleport confirmations |
| BadPackets Order (`packet-order`) | Attacking, digging or using items after the tick's movement | |
| BadPackets Pitch (`invalid-pitch`) | Looking further up or down than 90 degrees | |
| BadPackets Duplicate-State (`duplicate-state`) | Repeating reports vanilla only sends on change | Joining, respawning, world changes, riding |

## Limitations

Please read these before acting on flags.

- **A flag is evidence, not a verdict.** Look at how often and which checks a player triggers.
- **Client mods can trigger some checks without the player cheating:** `aim-step` reacts to the cinematic camera, zoom mods and
  controllers; `inventory-move` and `container-action` react to mods that allow walking or acting with a screen open.
- **Not judged:** the physics of elytra flight, vehicles, riptide and levitation, and anyone who is allowed to fly.
  Speed is only limited loosely in liquids.
- **Not detected, and not claimed:** walking on water, moving at full speed while eating, climbing ladders too fast,
  ignoring knockback, looting chests too fast, X-ray, ESP and anything else that only changes what the player sees.
- **Randomised cheats are harder.** Autoclickers with human-like variation and aim assistance that moves in real mouse steps are
  not caught by the rhythm and aim checks. Reach, crosshair and wall checks still apply to them.
- **Ping costs precision.** The slower a connection, the more positions a target may have had, so small reach advantages
  disappear in the margin on very slow connections.
- **The first attack on a mob** is not judged for reach or aim, because its movement is only recorded from then on. Players are
  always recorded. The ender dragon is skipped.
- **The player's own inventory** is never announced to the server when it opens, so only clicks in it can be judged.
- **Clients older than 1.21.2** joining through a translation plugin such as ViaVersion do not mark their ticks. AEGIS then falls
  back to movement packets and skips the checks that need exact ticks. This was only tested with a simulated old client.
- **Only Paper 1.21.4** is supported. On other versions AEGIS says so and stays disabled. Folia is not supported.

## How it works

- **Exact client ticks.** Since 1.21.2 the client marks the end of each of its ticks. AEGIS groups packets by these marks
  instead of by arrival time, so lag can bunch packets up without changing what they mean.
- **Known latency.** Once per server tick AEGIS sends the client a ping packet. The answer shows exactly which velocity, block
  change, effect or teleport the client had already received. Until then both the old and the new state are accepted.
  Evidence that depends on blocks also waits two ticks, in case the world changed and the client had not been told yet.
- **Movement prediction.** Each tick is compared with vanilla's own movement formula, continued from the player's previous
  tick, instead of a fixed speed limit.
- **No packet library.** Paper 1.21.4 runs with Mojang's names, and AEGIS only needs to read about 25 packet types. It hooks
  the player's Netty connection directly, so ProtocolLib or PacketEvents would add a dependency without a benefit. The price is
  that AEGIS is tied to 1.21.4.
- **Light by design.** Packets are read on the network threads, checks run once per client tick on the main thread, and world
  lookups beyond the blocks touching the player only happen when a tick looks unusual. In testing this took 5 to 8 microseconds
  per player and tick once the server had warmed up, and `/aegis` shows the value on your server. All data of a player is
  dropped when they leave.

## Building

Requires Java 21 and Maven:

```
cd aegis
mvn package
```

The result is `target/AEGIS.jar`. This also runs the unit tests.

Besides the unit tests, this version was run on Paper 1.21.4 with real, scripted 1.21.4 clients: every check against a client
that breaks exactly that rule, and about 80 legitimate situations (surfaces, potions, explosions, vehicles, elytra, building,
mining, PvP and more), directly and over a connection with 200 to 340 ms ping and lag spikes. The legitimate situations raised no flag.

| Package | Responsibility |
|---|---|
| `packet` | Netty hook, packet decoding, client ticks, latency |
| `movement` | Physics, surroundings, per-tick movement prediction |
| `combat` | Hitbox history, target rewinding, attack analysis |
| `data` | Per-player state |
| `check.*` | The checks, by category |
| `violation`, `alert`, `log` | Violation levels, chat alerts, log file |
| `config`, `command` | Configuration files, `/aegis` |
