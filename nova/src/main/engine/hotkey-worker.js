'use strict';
// Global hotkey watcher — polls GetAsyncKeyState on its own thread.
//
// Polling (rather than RegisterHotKey) is what makes "hold to click" and mouse
// side-button hotkeys possible, and it works no matter which window has focus.

const { parentPort } = require('worker_threads');
const { loadBackend } = require('./backend');

const backend = loadBackend();
const VK_SHIFT = 0x10, VK_CONTROL = 0x11, VK_MENU = 0x12;
const POLL_MS = 4;

let cfg = null; // { vk, ctrl, shift, alt, mode }
let paused = false;
let wasActive = false;

function modifiersDown() {
  return (!cfg.ctrl || backend.keyDown(VK_CONTROL))
    && (!cfg.shift || backend.keyDown(VK_SHIFT))
    && (!cfg.alt || backend.keyDown(VK_MENU));
}

/** { down, tapped }: tapped catches a press that began and ended between polls. */
function combo() {
  if (!cfg) return { down: false, tapped: false };
  const k = backend.keyState(cfg.vk);
  if (!k.down && !k.tapped) return k;
  return modifiersDown() ? k : { down: false, tapped: false };
}

setInterval(() => {
  if (!backend.real) return;
  if (!cfg || !cfg.enabled || paused) { wasActive = false; return; }
  const { down, tapped } = combo();
  if (down !== wasActive) {
    wasActive = down;
    parentPort.postMessage({ type: down ? 'down' : 'up' });
  } else if (!down && tapped) {
    parentPort.postMessage({ type: 'down' });
    parentPort.postMessage({ type: 'up' });
  }
}, POLL_MS);

// Report the app in front, and whether Windows will block input into it: a
// normal process may not click into one that runs as administrator.
if (backend.real) {
  const selfElevated = backend.selfElevated();
  parentPort.postMessage({ type: 'elevated', elevated: selfElevated });
  let last = '';
  setInterval(() => {
    let t = null;
    try { t = backend.foreground(); } catch (_) { return; }
    if (!t || t.own) return; // keep showing the last real target while NOVA is focused
    const target = { exe: t.exe, title: t.title, needsAdmin: !selfElevated && t.elevated };
    const key = JSON.stringify(target);
    if (key !== last) { last = key; parentPort.postMessage({ type: 'target', target }); }
  }, 400);
}

parentPort.on('message', (msg) => {
  if (!msg) return;
  if (msg.type === 'config') {
    cfg = msg.hotkey;
    // Avoid an immediate trigger if the key happens to be held while saving.
    wasActive = combo().down;
  } else if (msg.type === 'pause') {
    paused = !!msg.paused;
    wasActive = combo().down;
  }
});

parentPort.postMessage({ type: 'ready', real: backend.real });
