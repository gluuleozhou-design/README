'use strict';
const path = require('node:path');
const { Menu, Tray, nativeImage } = require('electron');

const image = (name) => nativeImage.createFromPath(path.join(__dirname, '..', 'assets', `${name}.png`));

/** Notification-area icon. Shows the state and the two actions that matter. */
class DuoTray {
  constructor({ open, connect, disconnect, quit }) {
    this.actions = { open, connect, disconnect, quit };
    this.icons = { off: image('tray-off'), on: image('tray-on') };
    this.tray = new Tray(this.icons.off);
    this.tray.on('click', open);
    this.key = null;
  }

  update({ state, title, server, canConnect }) {
    const key = JSON.stringify([state, title, server, canConnect]);
    if (key === this.key) return; // Statistics change every second; this does not.
    this.key = key;
    const off = state === 'disconnected' || state === 'error';
    this.tray.setImage(state === 'connected' ? this.icons.on : this.icons.off);
    this.tray.setToolTip(`DUO: ${title}${server && !off ? ` (${server})` : ''}`);
    this.tray.setContextMenu(Menu.buildFromTemplate([
      { label: title, enabled: false },
      { type: 'separator' },
      off
        ? { label: server ? `Connect to ${server.replace(/&/g, '&&')}` : 'Connect', enabled: canConnect, click: this.actions.connect }
        : { label: state === 'connecting' ? 'Cancel' : 'Disconnect', enabled: state !== 'disconnecting', click: this.actions.disconnect },
      { label: 'Open DUO', click: this.actions.open },
      { type: 'separator' },
      { label: 'Quit DUO', click: this.actions.quit },
    ]));
  }
}

module.exports = { DuoTray };
