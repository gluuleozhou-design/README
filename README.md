# Wraith Loader

A **true JVM runtime injector** and launcher for the [Wraith](client/README.md) Minecraft client.

Wraith Loader attaches the Wraith client into a **running** Minecraft JVM using the Java Attach
API, or installs it into a launcher instance so it loads cleanly on the next launch. The foundation
is pure JDK (no native code, cross‑platform), the client is recoded so the same jar boots under
either Fabric *or* runtime injection, and a JavaFX launcher wraps it all in the Wraith look.

> **Scope.** This is a mod loader / injector for *your own* client, in the same family as Fabric's
> own loader or a `-javaagent`. It does not defeat anti‑cheat and contains no detection‑evasion
> code. Only inject into games you run and are allowed to modify.

| Attach into a running game | Install into an instance |
|---|---|
| ![Attach view](docs/images/launcher-attach.png) | ![Install view](docs/images/launcher-install.png) |

*(Actual renders of the JavaFX launcher. The DIAGNOSTICS console shows live engine output.)*

---

## What's in the box

| Module | Language | What it is | Builds here? |
|---|---|---|---|
| **`agent/`** | Java (JDK only) | The injected payload — a `java.lang.instrument` agent (`premain` + `agentmain`) that grafts the client onto the game's own classloader and hands off to it. | ✅ |
| **`injector/`** | Java (JDK only) | The injection engine + CLI — Attach API, jar validation, instance discovery, install/remove, remove‑after‑close. | ✅ |
| **`gui/`** | Java + JavaFX | The launcher front‑end, wired to the engine. | ✅ |
| **`client/`** | Java + Fabric/Loom | **Wraith (Reflect edition)** — the lean, mixin‑free client, with its init **stubs recoded** so one jar boots under Fabric or injection. | ⚠️ needs Minecraft deps |
| **`client-nitro/`** | Java + Fabric/Loom | **Wraith Nitro (Reflect edition)** — the newest client, more modules, **mixin‑free**. Built for live **Attach**. Same recoded stubs, injectable like `client/`. | ⚠️ needs Minecraft deps |
| **`client-nitro-mixin/`** | Java + Fabric/Loom | **Wraith Nitro (Mixin edition)** — same Nitro modules, hooked with **Mixin**. Built for pre‑launch **Install**, where Fabric applies every mixin on launch. | ⚠️ needs Minecraft deps |

**Nitro is the default**, and it comes in two builds because the two injection modes want different
things:

- **Attach** (live, into a running game) uses the **reflect** build (`client-nitro/`) — mixins can't
  graft onto classes the game has already loaded, so the mixin‑free hook layer is what works live.
- **Install** (pre‑launch, into an instance) uses the **mixin** build (`client-nitro-mixin/`) —
  Fabric applies every mixin on launch, so you get the full hook set.

The launcher handles this for you: with **Nitro** selected, switching Attach/Install picks the
matching jar automatically (you'll see the build name and an *for Attach* / *for Install* chip
update). **Reflect** (`client/`) stays available as a lean option. You can always override with
**Browse** / `--client`. All three are runtime‑injectable the same way.

Everything except the client modules builds and runs with nothing but a JDK 21. `client/`,
`client-nitro/` and `client-nitro-mixin/` are independent Fabric/Loom builds that need the
Minecraft + Yarn + Fabric dependency graph, so they are built separately on a dev machine.

---

## How runtime injection actually works

```
   ┌─────────────┐   Java Attach API    ┌──────────────────────────┐
   │  injector   │ ───────────────────▶ │   running Minecraft JVM   │
   │  / launcher │  VirtualMachine      │                          │
   └─────────────┘   .attach(pid)       │   ┌──────────────────┐   │
          │          .loadAgent(agent)  │   │  wraith-agent    │   │  agentmain(inst)
          │                             │   │  • probe env     │   │
          │                             │   │  • graft client  │──▶│  Knot classloader
          │   reads handshake  ◀────────┼───│    jar onto the  │   │   gets the client jar
          │   (capabilities)            │   │    game loader   │   │
          │                             │   │  • call ─────────┼──▶│  dev.wraith.agent
          ▼                             │   └──────────────────┘   │   .InjectedEntry.inject()
    InjectResult                        │          ▼               │        ▼
                                        │   WraithClient.bootstrapFromAgent()  (on client thread)
                                        └──────────────────────────┘
```

1. The injector **attaches** to the target JVM and **loads the agent** (`VirtualMachine.loadAgent`).
2. The agent **probes** the JVM (Fabric? mixins up? which loader owns the game? how many classes are
   already loaded?), installs a retransform‑capable instrumentation surface, and **grafts the client
   jar onto the loader that owns the game** — on Fabric that's Knot's loader, not the system loader,
   via Fabric's own `addToClassPath` with reflective fallbacks.
3. The agent reflectively calls the client's one stable entry, `dev.wraith.agent.InjectedEntry`,
   which marshals onto the Minecraft client thread and calls `WraithClient.bootstrapFromAgent()`.
4. The agent writes a JSON **handshake** back; the injector turns it into an honest per‑capability
   report.

### Two modes, and what each can honestly do

| | **Attach** (live, into a running game) | **Install** (pre‑launch, into an instance) |
|---|---|---|
| Mechanism | Attach API → `agentmain` | drop into `mods/`, or `-javaagent` → `premain` |
| Persists on disk | No — gone when the game closes | Yes, until removed |
| Mixin‑powered hooks | Only those already applied at launch (classes already loaded can't be re‑mixined) | **Full** — Fabric applies every mixin on launch |
| Best for | toggling Wraith on in a game that's already up; dev iteration | the everyday "install my client" flow (the launcher screenshot) |

This split is a real property of the JVM, not a limitation of the tool: once a class is loaded, you
can retransform its method bodies but not graft new fields/interfaces/mixins onto it. Wraith Loader
is explicit about it — the capability read‑out after every attach tells you exactly what's live.

---

## Build

Requirements: **JDK 21**.

```bash
# the injector + agent + launcher (everything you run)
./gradlew build

# a runnable launcher under gui/build/install/gui/
./gradlew :gui:installDist

# a runnable CLI under injector/build/install/injector/
./gradlew :injector:installDist
```

Build a **client** separately (needs internet access to Mojang/Fabric maven). Build either edition,
or both:

```bash
# Reflect edition (lean, mixin-free)
./gradlew -p client build
# -> client/build/libs/wraith-0.1.0.jar

# Nitro — reflect build (for Attach)
./gradlew -p client-nitro build
# -> client-nitro/build/libs/wraith-nitro-reflect-0.1.0-nitro-reflect.jar

# Nitro — mixin build (for Install)
./gradlew -p client-nitro-mixin build
# -> client-nitro-mixin/build/libs/wraith-nitro-0.1.0-nitro.jar
```

Any of these jars is a file you can inject — point the launcher's **Browse** (or `--client`) at it,
or use the Reflect / Nitro toggle in the launcher's *Client build* card (Nitro picks its reflect or
mixin build automatically from the mode).

## Build a standalone Windows EXE

On Windows, install **JDK 21** and **WiX Toolset 3.x** (with its tools on `PATH`), then run:

```bat
build-windows-exe.bat
```

The installer is written to `gui\build\windows-exe\Wraith Loader-1.0.2.exe`. It bundles the Java runtime, launcher dependencies, and `wraith-agent.jar`. This task must be run on Windows; it cannot produce a Windows installer from Linux or macOS.

> **Reinstalling / upgrading — do a clean install.** Windows Installer treats the *same* app version
> as "already installed" and quick-exits without replacing anything, and early builds carried
> different upgrade codes so a new install could sit *alongside* an old one. To be safe: open
> **Settings → Apps → Installed apps**, search "Wraith", and **uninstall every "Wraith Loader" entry**
> (there may be more than one), then install the new `.exe`. Open **About** in the launcher to confirm
> you're on the expected version. From 1.0.1 on the build carries a stable `--win-upgrade-uuid`, so
> future version bumps upgrade cleanly.

If the launcher ever fails to open, it writes a report to
`%LOCALAPPDATA%\WraithLoader\logs\wraith-loader.log` and `...\logs\startup-error.log`, and shows the
error in a window instead of exiting silently.

## Run

**Launcher (GUI):**

```bash
./gui/build/install/gui/bin/gui
# point -Dwraith.agent.jar=... at the agent if it isn't auto-found:
GUI_OPTS="-Dwraith.agent.jar=$(ls agent/build/libs/wraith-agent-*.jar)" ./gui/build/install/gui/bin/gui
```

**CLI:**

```bash
injector scan                                         # list attachable JVMs (Minecraft first)
injector instances                                    # list Prism/MultiMC/vanilla instances
injector inspect  path/to/wraith-1.0.0.jar            # validate + show metadata
injector inject   --pid 12345 --client wraith.jar --remove-after-close
injector install  --instance "PvP 1.21.4" --client wraith.jar --mode mods
injector remove   --instance "PvP 1.21.4"
```

## Verify it really injects

`scripts/selftest.sh` performs a **real cross‑process injection** with no Minecraft involved: it
launches a throwaway target JVM, attaches, loads the agent, grafts a dummy client, and checks that
injected code ran *inside* the target and wrote proof from there.

```bash
bash scripts/selftest.sh
# == SELF-TEST PASSED: real cross-process injection works ==
```

---

## The client "stub recode"

Wraith was a pure Fabric mod: it only came up through Fabric's `ClientModInitializer`. For runtime
injection the init path was refactored (`client/src/main/java/dev/wraith/WraithClient.java`) so the
same jar boots either way:

- `onInitializeClient()` and the new `bootstrapFromAgent()` both funnel into one guarded `start()`,
  split into `initSystems()` (construct subsystems) and `registerHooks()` (wire Fabric events) — so
  initialisation happens **exactly once**, however Wraith was loaded.
- New `dev.wraith.agent.InjectedEntry` / `RuntimeInjection` are the stable handoff the agent calls;
  they marshal onto the client thread, attempt best‑effort late mixin registration, and greet the
  player if injected mid‑game.
- The built jar is tagged `Wraith-Runtime-Injectable` and carries `dev/wraith/agent/InjectedEntry`,
  which is how the injector recognises an injection‑ready build.

See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for the full design, the classloader‑graft
strategy chain, and the handshake protocol.

## Project layout

```
wraith-loader/
├── agent/        java.lang.instrument agent (premain + agentmain)   [JDK only]
├── injector/     Attach API engine + CLI + unit tests               [JDK only]
├── gui/          JavaFX launcher                                     [JDK + JavaFX]
├── client/       Wraith (Reflect edition) — Fabric/Loom, recoded stubs [needs Minecraft]
├── client-nitro/ Wraith Nitro (Reflect) — more modules, for Attach     [needs Minecraft]
├── client-nitro-mixin/ Wraith Nitro (Mixin) — for pre-launch Install   [needs Minecraft]
├── scripts/      selftest.sh — real end-to-end injection proof
└── docs/         architecture & capability notes
```
