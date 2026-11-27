# Wraith Loader — architecture

This document describes how the injector, agent and client fit together, and the design decisions
behind the "ultra‑solid foundation" goal.

## Design principles

1. **The foundation is Java.** True JVM runtime injection means the Java Attach API
   (`com.sun.tools.attach.VirtualMachine`) plus a `java.lang.instrument` agent. Both are Java‑native;
   a C#/other front‑end would have to shell out to Java anyway. Keeping the core in one language
   makes it cross‑platform, compilable/testable without a game, and free of glue failure modes.
2. **No game dependency below the client boundary.** The agent and injector depend only on the JDK.
   The agent never imports a Minecraft type — it reaches the game exclusively through the client's
   one reflective entry point. This is what lets the whole foundation build and be unit‑tested on a
   machine with no Minecraft.
3. **Honesty over theatre.** The agent reports a real per‑capability verdict derived from the JVM's
   actual state (Fabric present? mixins up? classes already loaded?). It never claims a capability
   the JVM can't provide.

## Module boundaries

```
agent  ──(no deps)──────────────▶ JDK only
injector ──(no deps)────────────▶ JDK only (jdk.attach)
gui  ──────────────▶ injector, JavaFX
client ────────────▶ Minecraft, Fabric, Mixin   (published: dev.wraith.agent.InjectedEntry)
```

The only contract that crosses the process boundary is:

```java
// published by the client jar, called reflectively by the agent inside the game:
public static String dev.wraith.agent.InjectedEntry.inject(
        java.lang.instrument.Instrumentation inst,
        java.util.Map<String,String> options);
```

`Instrumentation` and `Map` are platform types visible to every classloader, so the handoff needs no
shared library between agent and client. (The self‑test exercises exactly this contract with a dummy
`InjectedEntry`, which is why a green self‑test proves the real handoff too.)

## The agent pipeline (`agent/`)

`WraithAgent.premain` / `agentmain` both run one pipeline (`engage`):

1. **`AgentOptions`** parses the `;`‑separated `key=value` arg string. Values are percent‑encoded so
   paths with spaces/`;`/`=` survive the attach protocol (which passes one un‑escaped string).
2. **`AgentLog`** logs to stderr (captured by the game's launcher), mirrors to a file, and keeps an
   in‑memory transcript for the handshake. It never throws.
3. **`EnvProbe`** inspects `inst.getAllLoadedClasses()` to find: Fabric Loader, the Mixin subsystem,
   the classloader that defines the game, and how many classes are already loaded.
4. A retransform‑capable **`WraithTransformer`** is installed — the framework‑free hook surface and
   proof the instrumentation pipeline is live.
5. **`ClasspathAugmentor`** grafts the client jar onto the right loader (see below).
6. The agent reflectively invokes **`InjectedEntry.inject`** on that loader.
7. **`InjectionReport`** is written to the handshake file as JSON.

Re‑entrancy: a static `AtomicBoolean` guards against a double attach engaging twice.

## Classloader grafting — the crux

On a Fabric game the game classes are owned by **Knot's** classloader, not the system loader. A mod
loaded by the system loader could never reference `net.minecraft.*`. `ClasspathAugmentor` tries, in
descending fidelity:

1. **`fabric-knot`** — `FabricLauncherBase.getLauncher().addToClassPath(path)` (and the older package
   name), the supported, mapping‑aware route. Target loader = Knot.
2. **`reflect-addurl`** — walk the game loader's class hierarchy for `addUrlFwd`/`addURL`/`addUrl`
   and invoke it. Covers URLClassLoader‑based and older Knot variants.
3. **`system-append`** — `Instrumentation.appendToSystemClassLoaderSearch(JarFile)`. Correct for
   vanilla/non‑Fabric targets and client code that never touches Minecraft types; the reliable last
   resort (and the strategy the self‑test exercises).

The chosen loader is what the agent then uses to load `InjectedEntry`.

## Mixins and the live‑injection ceiling

Wraith's gameplay hooks are SpongePowered mixins compiled into the client jar. Fabric applies them
with its transformer **as classes load**. Two consequences:

- **Pre‑launch (`premain` / mods install):** classes haven't loaded yet, so mixins apply with full
  power. This is the robust path and what the launcher's "install into instance" does.
- **Live attach (`agentmain`):** classes the game already loaded can only be *retransformed*
  (method‑body swaps) — you cannot add the fields/interfaces/shadows a mixin needs. So newly‑grafted
  mixins can't retroactively apply to already‑loaded classes. `RuntimeInjection` still attempts
  best‑effort late `Mixins.addConfiguration(...)` for not‑yet‑loaded classes, and brings up all of
  Wraith's event‑driven and non‑mixin systems. The capability report states precisely which bucket
  you're in.

This ceiling is a property of the JVM, documented rather than hidden.

## The client stub recode (`client/`)

`WraithClient` originally initialised only via Fabric's `onInitializeClient`. It now funnels both
entry points into one guarded path:

- `start(boolean viaAgent)` — guarded by a static `started` flag so init runs exactly once.
  - `initSystems()` — construct settings/themes/hud/modules/etc. (no event wiring).
  - `registerHooks()` — register tick/frame/HUD/lifecycle events; if injected mid‑game, greet the
    player immediately (the JOIN event has already fired).
- `bootstrapFromAgent()` — the static entry the agent path calls; a no‑op if Wraith is already up
  (e.g. it was also installed as a normal mod), so double‑loading is safe.
- `dev.wraith.agent.InjectedEntry` → `RuntimeInjection` — the stable, game‑facing handoff: marshals
  onto the client thread via `MinecraftClient.execute`, because the game may only be touched there.

## The injector engine (`injector/`)

- **`ProcessScanner`** — `VirtualMachine.list()` for attachable JVMs, enriched with the full command
  line (`/proc/<pid>/cmdline` on Linux, else the VM descriptor). `analyze(cmdline)` is a pure
  function classifying Minecraft/loader/launcher/version — unit‑tested directly.
- **`JarInspector`** — validates the archive, SHA‑256, parses `fabric.mod.json` (via `MiniJson`, a
  ~200‑line dependency‑free JSON reader), detects `InjectedEntry` and agent manifests.
- **`InstanceScanner`** — finds Prism/MultiMC/PolyMC instances (`instance.cfg`, `mmc-pack.json`) and
  vanilla `.minecraft`.
- **`Attacher`** — attach, `loadAgent`, read back the handshake into an `InjectResult`; also a light
  system‑properties probe that doesn't load the agent.
- **`InstallEngine`** — `mods/` and `-javaagent` installs, removal, and `removeWhenProcessExits`
  (the "remove after close" behaviour) via `ProcessHandle.onExit`.
- **`Injector`** — the façade the CLI and GUI both drive, so they never diverge.

## Handshake protocol

The agent writes JSON to the `handshake` path; `loadAgent` blocks until `agentmain` returns, so the
file exists by the time the injector reads it. Fields: `ok`, `phase`, `fabricPresent`,
`fabricMixinsPresent`, `targetClassLoader`, `classpathStrategy`, `loadedClassCount`, `clientStatus`,
`message`, `capabilities{}`, `transcript[]`. The injector parses it with the same `MiniJson`.

## Security scope

Wraith Loader is a mod loader/injector for a client the operator owns — the same capability Fabric or
a `-javaagent` flag already grants. It contains no anti‑cheat evasion, no memory tampering of other
processes, and no network component. Discovery is limited to JVMs the current user can already attach
to. Treat injecting into games you don't control, or onto servers that forbid client mods, as out of
scope.
