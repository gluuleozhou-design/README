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

function comboDown() {
  if (!cfg || !backend.keyDown(cfg.vk)) return false;
  if (cfg.ctrl && !backend.keyDown(VK_CONTROL)) return false;
  if (cfg.shift && !backend.keyDown(VK_SHIFT)) return false;
  if (cfg.alt && !backend.keyDown(VK_MENU)) return false;
  return true;
}

setInterval(() => {
  if (!backend.real) return;
  if (!cfg || !cfg.enabled || paused) { wasActive = false; return; }
  const active = comboDown();
  if (active !== wasActive) {
    wasActive = active;
    parentPort.postMessage({ type: active ? 'down' : 'up' });
  }
}, POLL_MS);

parentPort.on('message', (msg) => {
  if (!msg) return;
  if (msg.type === 'config') {
    cfg = msg.hotkey;
    // Avoid an immediate trigger if the key happens to be held while saving.
    wasActive = comboDown();
  } else if (msg.type === 'pause') {
    paused = !!msg.paused;
    wasActive = comboDown();
  }
});

parentPort.postMessage({ type: 'ready', real: backend.real });
