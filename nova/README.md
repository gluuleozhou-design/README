# NOVA Autoclicker

A precision autoclicker for Windows. The UI is HTML/CSS running in Electron (bundled Chromium), and the clicks come from a native engine thread that calls Win32 `SendInput` directly.

![NOVA](assets/icon.png)

## Download / run

`npm run dist` builds **`dist/NOVA-1.1.0-portable.exe`**, a single self-contained exe with nothing to install. Settings are saved to `%APPDATA%\nova-autoclicker\settings.json`.

> The exe is not code-signed, so Windows SmartScreen may say "Windows protected your PC" the first time.
> Click **More info → Run anyway**.

## Features

| | |
|---|---|
| **Click mode** | Left, Right, Middle, Mouse 4, Mouse 5. Swapped primary/secondary buttons are handled. |
| **Rate** | Set it as CPS (0.001 – 50,000) **or** as an exact interval in h / m / s / ms (fractional ms, down to 20 µs). The two are linked. |
| **Click type** | Single, double or triple per tick. |
| **Randomization** | ±0–90 % jitter on every gap, to make timing look human. |
| **Press length** | *Auto* holds each press for up to 25 ms so games see it, *Instant* sends down/up together, *Custom* uses your own time. |
| **Timing precision** | *Efficient* (sleep only, lowest CPU), *Balanced* (hi-res sleep + short spin, the default), *Exact* (spins on a time-critical thread). |
| **Position** | Follow the cursor, or lock clicks to a fixed screen point (with a crosshair picker that works across monitors). |
| **Stop after** | Never, after N clicks, or after N seconds. |
| **Hotkey** | Any key (with Ctrl/Shift/Alt) or Mouse 3/4/5. Works globally. *Toggle* or *Hold-to-click* mode. |
| **Window guard** | Never clicks on NOVA itself, so the Start button is safe to use. It checks which window is really on top, so NOVA can sit behind a game. |
| **Target check** | Shows the app you last had in front, and offers to restart NOVA as administrator when Windows would otherwise block its clicks. |
| **Live meter** | Measured CPS, click count and a short history graph while running. |

## Clicking in games

Most games sample the mouse once per rendered frame. A press that starts and ends between two frames never happened as far as they are concerned, so the default press length keeps the button down longer than a 60 fps frame. It also means a 60 fps game can register at most about 30 separate clicks per second, whatever the CPS setting. Many servers forbid autoclickers, so check the rules first.

`test/win/` holds a small Win32 "game" and a runner that measures this. Frame-sampled clicks seen, out of those sent (Wine, 60 fps):

| | 1.0 | 1.1 |
|---|---:|---:|
| 10 CPS | 0 / 20 | 20 / 20 |
| 15 CPS | 0 / 30 | 30 / 30 |
| 25 CPS | 0 / 50 | 50 / 50 |
| 15 CPS, NOVA's window behind the game | 0 / 30 | 30 / 30 |

## How it reaches thousands of CPS cleanly

* **Native injection.** `SendInput` is called through [Koffi](https://koffi.dev) (a prebuilt N-API FFI), with no helper process, no PowerShell and no per-click allocation. The `INPUT` records are prebuilt in a Buffer, and the layout is checked against the Windows SDK headers.
* **Dedicated engine thread.** The click loop runs on a `worker_thread` at `THREAD_PRIORITY_HIGHEST` (`TIME_CRITICAL` in *Exact* mode), with `timeBeginPeriod(1)` set. The UI and the main process can't stall it.
* **Drift-free schedule.** Clicks are placed on an absolute timeline (`due += interval`), so the error never adds up.
* **Hybrid waiting.** Long gaps sleep on `Atomics.wait`, which Stop interrupts instantly. Short gaps use a **high-resolution waitable timer** (`CREATE_WAITABLE_TIMER_HIGH_RESOLUTION`), and the last fraction of a millisecond is spun on the high-resolution clock.
* **Atomic batching.** If several clicks are due within one timer tick (for example at 10,000+ CPS), they go out in one `SendInput` call, which Windows inserts into the input stream without interleaving.
* **Not throttled in the background.** Windows 11 coarsens timers and slows down programs whose window is covered. NOVA opts out, and its own graphics stop animating while another app has focus.
* **No bursts.** After a system stall, any backlog older than 50 ms is dropped and the timeline re-syncs. Nothing is fired all at once.

Measured accuracy of the scheduler over 2 s runs (version 1.0, simulated input):

| target CPS | efficient | balanced | exact |
|---:|---:|---:|---:|
| 15 | 15.0 | 15.0 | 15.0 |
| 1,000 | 1,000.1 | 999.8 | 1,000.2 |
| 10,000 | 9,998.4 | 9,999.1 | 9,998.4 |
| 50,000 | 49,989 | 49,993 | 49,991 |

> Most applications cannot *process* tens of thousands of clicks a second, even though NOVA can generate them.
> If a target app lags, lower the rate or use the *Efficient* profile.
> Windows also blocks injected input into programs running **as administrator** unless NOVA is elevated too.

## Develop

```bash
npm install
npm start          # run the app (on non-Windows it runs in simulation mode, without sending real clicks)
npm run dist       # build dist/NOVA-<version>-portable.exe (works from Linux too; no Wine needed)
npm run dist:setup # optional NSIS installer
```

```
src/main/main.js                  window, IPC, hotkey → engine wiring, position picker
src/main/settings.js              defaults, validation, persistence
src/main/engine/engine.js         main-thread controller (shared memory, stats, self-healing worker)
src/main/engine/clicker-worker.js the click loop
src/main/engine/hotkey-worker.js  global hotkey polling (GetAsyncKeyState)
src/main/engine/backend.js        Win32 bindings (SendInput, timers, cursor) + mock backend
src/main/elevate.js               restart as administrator
src/renderer/scene.js             the WebGL backdrop: black hole, planet, stars, frame glow
src/renderer/                     the rest of the UI (HTML/CSS/JS, sandboxed, strict CSP)
test/win/                         click visibility test against a stand-in game
```

Fonts: Sofia Sans Semi Condensed (SIL OFL 1.1, see `src/renderer/fonts/OFL-SofiaSans.txt`).
