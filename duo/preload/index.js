'use strict';
// The only bridge between the interface and the main process. It exposes named
// functions, never ipcRenderer itself.
const { contextBridge, ipcRenderer } = require('electron');

const call = (channel) => (...args) => ipcRenderer.invoke(channel, ...args);
const listen = (channel) => (fn) => {
  ipcRenderer.on(channel, (_event, value) => fn(value));
};

contextBridge.exposeInMainWorld('duo', {
  state: call('app:state'),
  openLink: call('app:openLink'),
  guide: call('app:guide'),
  connect: call('vpn:connect'),
  disconnect: call('vpn:disconnect'),
  leakCheck: call('vpn:leakCheck'),
  pickFile: call('profiles:pickFile'),
  importText: call('profiles:importText'),
  saveProfile: call('profiles:save'),
  updateProfile: call('profiles:update'),
  removeProfile: call('profiles:remove'),
  setDefaultProfile: call('profiles:setDefault'),
  selectProfile: call('profiles:select'),
  testProfile: call('profiles:test'),
  setSettings: call('settings:set'),
  clearHistory: call('history:clear'),
  diagnostics: call('diagnostics:get'),
  copyDiagnostics: call('diagnostics:copy'),
  saveDiagnostics: call('diagnostics:save'),
  onVpn: listen('push:vpn'),
  onData: listen('push:data'),
});
