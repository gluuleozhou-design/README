# Wraith Nitro — Reflect Edition

**This is Wraith Nitro on the Reflect hook layer.** Every Nitro module upgrade, setting, the Nitro
tag, flame marks, embers and watermark are here, unchanged; only the way the client attaches to
Minecraft is Reflect's (below). How it was made: a three-way merge of Nitro's changes (main → Nitro)
onto the Reflect Edition (main → Reflect). Nitro Reflect differs from Nitro only in the 12 files
where Reflect itself differs from main (the hook wiring), and Nitro's own new code needed just two
translations: Hover Totem's inventory overlay reads the screen position through
`Accessors.screenX/screenY` and Fullbright sets gamma through `Accessors.setOptionValue`, both
instead of mixin accessors. Mod id `wraith_reflect`, version `0.1.0-nitro-reflect`, jar
`wraith-nitro-reflect`. The Nitro Launcher recognises it (and replaces any other Wraith edition on
install, so only one is ever in a mods folder).

---

A separate, **mixin-free** build of the Wraith client. Same modules and gamesense as the main
edition; what changed is *how* it attaches to Minecraft. Instead of Mixin (compile-time bytecode
weaving through a refmap), every hook is a plain-Java mechanism: Fabric API events, cached
`MethodHandle`s, GLFW callback wrapping, a Netty pipeline handler, and — only for the few
render-pipeline features that have no other route — a small optional instrumentation agent.

The point of the rework is the engineering, not new behaviour: a cleaner, more debuggable hook layer
that survives version bumps far better than Mixin (most breakage becomes a name change in one table,
not a silent injection failure).

## What replaces each mixin

| Old mixin | Reflect mechanism | Where |
|---|---|---|
| `KeyboardMixin`, `MouseMixin` (+ their invokers) | Wrap the window's GLFW key/mouse-button callbacks; Wraith's own presses call Minecraft's stored callback directly | `hook/InputHook.java` |
| 11 `@Accessor`/`@Invoker` mixins | Cached `MethodHandle`s, resolved by name | `hook/Accessors.java`, `hook/Mapped.java`, `hook/Names.java` |
| `ClientPlayNetworkHandlerMixin` | A Netty inbound handler added to the connection on join (reads chunk/block/status packets; drops chunk-unload while "remember chunks" is on) | `hook/PacketHook.java` |
| `ClientPlayerInteractionManagerMixin` (attack) | Fabric `AttackEntityCallback` | `hook/Hooks.java` |
| `PlayerEntityMixin` (reach) | An attribute modifier on the player's interaction-range attributes each tick | `hook/Hooks.java` |
| `MinecraftClientMixin.render`, `KeyBindingMixin`, `GameOptionsMixin` (write/keys) | Fabric tick/HUD events already in `WraithClient`; keybinds re-read by polling | `WraithClient.java` |
| `CameraMixin`, `GameRendererMixin.renderHand`, `EntityMixin.changeLookDirection`, `KeyboardInputMixin`, `MouseMixin.updateMouse` (Freelook) | Instrumentation agent → `WraithHooks` | `hook/WraithHooks.java`, `hook/agent/` |
| `AbstractBlockStateMixin`, `BlockRenderManagerMixin`, `WorldRendererMixin`, `EntityRenderDispatcherMixin` (X-ray) | Instrumentation agent → `WraithHooks` | same |
| `MinecraftClientMixin.hasOutline`, `EntityMixin.getTeamColorValue`/`shouldRender(D)` (glow-outline ESP) | Instrumentation agent → `WraithHooks` | same |

## The agent (and its flag)

Freelook, X-ray, and the ESP **Outline** style sit deep in the render pipeline — no Fabric event, no
reflectable field. They're handled by a tiny `java.lang.instrument` agent that adds a single call to
`dev.wraith.hook.WraithHooks` at the head or tail of a fixed list of Minecraft methods. It is built
and launched separately — see `agent/BUILD.md` — with one JVM flag:

```
-javaagent:/path/to/wraith-agent.jar
```

Without the flag the mod loads and runs as normal; those three features simply stay off. The agent
adds **no** hook that changes anything sent to a server.

## Deliberately not included

The main edition's server-deception features are **removed** from this edition, not ported: the
`Cloak` module (reporting the client to servers as "vanilla", plus its hide-from-view behaviour),
`SilentAim`, and `ServerRotation` (sending the server a rotation different from your camera). They
exist only to hide activity from a server/anticheat, which is out of scope for Wraith and pointless
in the single-player / private / permitted use this client is for. Removing them also leaves a
cleaner build with no desync surface.

## Parity hooks (`hook/ParityHooks.java`)

A bug check against the mixin build found four mixin hooks this edition had no equivalent for.
They're now done without mixins, so behaviour matches the mixin build:

| Mixin | What it did | Reflect equivalent |
|---|---|---|
| `ClientPlayerEntityMixin` | Around `sendMovementPackets`: the sprint state the server was told, then a fresh attack/switch window | End of the client tick, before any module, when the player ticked and isn't riding (no Wraith code runs between the packet and there) |
| `KeyBindingMixin`, `GameOptionsMixin.write` | Re-read your keybinds the moment one changes | Every tick, the bound key of each binding Wraith uses is compared; a change re-reads at once (before: only on the 1 s poll) |
| `PlayerListHudMixin` | The Wraith mark before Wraith users' tab names | Each tick the entry's tab name is set to the marked name (team colours and prefix kept); a server rename is picked up and re-marked; unmarking restores the server's name |
| `ClientChunkManagerMixin` | Chunk map at least Freelook's memory radius | `updateLoadDistance` sizes the map to the memory radius; redone when the server changes the view distance |

Reach also now lifts only past what every other modifier already gives (the mixin's `max`), not on
top of it.

## Known limitations of this edition

- **Frame timing (fixed in Nitro Reflect 0.2.1):** aim, click timing and every module's per-frame step
  used to run from the HUD as a fallback, once every 150 ms (about 6 times a second) whenever the
  agent wasn't loaded, which made aiming jerky and broke Trigger Bot, Auto Mace, Safe Anchor and
  friends. Frames now run every frame from Fabric's world-render start (or the agent's frame hook
  when it's loaded, or the HUD when no world is drawn). `wraith/compat.txt` shows which source ran.
- **Without the agent** (no `-javaagent`): Freelook won't turn on (it says why instead of taking
  your clicks and keys), the ESP Outline style draws boxes instead, and Diagnostics' Health check
  notes the agent is off. Everything else runs exactly as in the mixin build.
- **Production names (fixed in Nitro Reflect 0.2.0):** a shipped game runs on
  intermediary names (`field_1661`, `class_310`), not the named ones. Every name the edition
  reaches by reflection now carries its 1.21.4 intermediary name (`hook/Names.java`, and
  `AgentNames.java` for the agent), filled from yarn 1.21.4 and checked against Fabric's published
  intermediary file by `tools/mappings/`. Before this the slots were empty, which is why modules
  crashed and the custom font fell back to vanilla's in a real install. A lookup that still misses
  (a different game build) is logged once and only that feature turns off; nothing throws.
  Diagnostics' Health check lists anything that's off. The agent only loads at launch.
- The ESP **Box** style is fully native (drawn in a world-render event) and needs no agent; only the
  **Outline** style does.

## Verifying

Type-checks through the project's stub harness exactly as cleanly as the main edition
(`SRC=.../wraith-reflect/src/main/java sh stubgen/check.sh`): zero errors that main doesn't also
have. The agent type-checks against ASM separately. As with the main edition, none of this has been
run inside Minecraft from here — it needs a real Fabric build and in-game testing.
