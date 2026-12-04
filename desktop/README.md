# Wraith Loader — desktop app (Electron)

The launcher front‑end. **Electron (Chromium)** renders the HTML UI and talks to the **Java backend**
(`dev.wraith.injector.bridge.BridgeServer`) over a small stdio JSON protocol. Chromium does the
rendering — GPU‑accelerated, fast, with real transparent rounded corners — while the Java Attach API
does the actual injection into Minecraft.

```
 ┌──────────────── Electron (main.js) ────────────────┐
 │  BrowserWindow  ── preload.js ──►  renderer (HTML)  │   window.javaBridge.send(action,json)
 │       │                                   ▲         │   WraithUI.<fn>(...)   ◄── relayed
 │   spawn child                             │ IPC     │
 │       ▼                                   │         │
 │  java -cp wraith-injector.jar BridgeServer│         │   stdin : {"action","payload"}
 │  (bundled jre/) ──────────────────────────┘         │   stdout: {"ui","args"}
 └─────────────────────────────────────────────────────┘
        │ Java Attach API → agentmain → graft client → Minecraft JVM
```

## Build the Windows installer

Requirements: **Node.js 18+** and a **JDK 21** with `JAVA_HOME` set (the build runs Gradle to make the
jars and `jlink` to bundle a ~40 MB runtime).

```bash
cd desktop
npm install          # once
npm run dist         # -> desktop/dist/Wraith Loader Setup <ver>.exe
```

Or from the repo root, double‑click **`build-windows-exe.bat`** (it does the two steps above).

`npm run dist` first runs `scripts/prepare-resources.js`, which:
1. builds `:injector:jar` and `:agent:jar` (via `../gradlew`),
2. copies them into `resources/` as `wraith-injector.jar` / `wraith-agent.jar`,
3. `jlink`s a minimal `resources/jre/` (`java.base` + `jdk.attach`),

then `electron-builder` packages everything into a single NSIS installer that bundles Chromium, the
JRE and both jars — no Java install needed on the target machine.

## Run in development

```bash
cd desktop
npm install
npm start            # prepares resources, then launches Electron against the local jars
```

(`npm run start:nobuild` skips the resource rebuild if the jars/JRE are already in `resources/`.)

## Layout

| File | What it is |
|---|---|
| `main.js` | Electron main process: the window, spawns the Java backend, routes actions. |
| `preload.js` | Exposes `window.javaBridge` and relays backend `WraithUI.*` calls into the page. |
| `renderer/index.html` | The GUI (self‑contained: fonts + icons embedded). |
| `scripts/prepare-resources.js` | Builds the jars + a minimal JRE into `resources/`. |
| `resources/` | Bundled at build time: `wraith.ico`, `wraith.png`, and (generated) the jars + `jre/`. |

The window is frameless + transparent; its chrome (title bar, min/close, drag) is drawn in the page.
Native file dialogs, opening the data folder/links, and the clipboard are handled in `main.js`; every
other action goes to the Java backend.
