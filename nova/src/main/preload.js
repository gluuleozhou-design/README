'use strict';
// Narrow, explicit bridge between the sandboxed UI and the main process.

const { contextBridge, ipcRenderer } = require('electron');

function on(channel) {
  return (fn) => {
    const handler = (_e, payload) => fn(payload);
    ipcRenderer.on(channel, handler);
    return () => ipcRenderer.removeListener(channel, handler);
  };
}

contextBridge.exposeInMainWorld('nova', {
  getState: () => ipcRenderer.invoke('nova:get-state'),
  setSettings: (patch) => ipcRenderer.invoke('nova:set-settings', patch),
  resetSettings: () => ipcRenderer.invoke('nova:reset-settings'),
  restartAsAdmin: () => ipcRenderer.invoke('nova:restart-admin'),
  start: () => ipcRenderer.send('nova:start'),
  stop: () => ipcRenderer.send('nova:stop'),
  toggle: () => ipcRenderer.send('nova:toggle'),
  hotkeyCapture: (capturing) => ipcRenderer.send('nova:hotkey-capture', !!capturing),
  pickStart: () => ipcRenderer.send('nova:pick-start'),
  pickDone: () => ipcRenderer.send('nova:pick-done'),
  pickCancel: () => ipcRenderer.send('nova:pick-cancel'),
  windowAction: (action) => ipcRenderer.send('nova:window', action),
  onState: on('nova:state'),
  onStats: on('nova:stats'),
  onTarget: on('nova:target'),
  onInfo: on('nova:info'),
  onError: on('nova:error'),
  onPickResult: on('nova:pick-result'),
  onPickCursor: on('nova:pick-cursor'),
});
