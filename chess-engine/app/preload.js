const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('engine', {
  start: () => ipcRenderer.invoke('engine:start'),
  search: (moves, movetime) => ipcRenderer.invoke('engine:search', moves, movetime),
  cancel: () => ipcRenderer.invoke('engine:cancel'),
  onInfo: (f) => ipcRenderer.on('engine:info', (_e, info) => f(info)),
});
