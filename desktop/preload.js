// Preload: wire the page's existing bridge contract to Electron IPC.
//
// The page (unchanged from the JavaFX build) talks to the backend through two globals:
//   • window.javaBridge.send(action, jsonString)   — UI → backend
//   • window.WraithUI.<fn>(...)                     — backend → UI
//
// contextIsolation is off for this trusted, fully local page, so the preload shares `window`
// with the renderer: it installs javaBridge here and calls WraithUI (defined by the page) when
// the main process relays backend events.
const { ipcRenderer } = require('electron');

window.javaBridge = {
  send(action, json) {
    try {
      ipcRenderer.send('wraith:send', String(action), json == null ? '{}' : String(json));
    } catch (e) {
      // never let a bridge hiccup throw into the page
    }
  }
};

// backend → UI: {"ui":fn,"args":[...]}  ->  WraithUI.fn(...args)
ipcRenderer.on('wraith:ui', (_event, fn, args) => {
  try {
    const api = window.WraithUI;
    if (api && typeof api[fn] === 'function') {
      api[fn].apply(api, Array.isArray(args) ? args : []);
    }
  } catch (e) {
    // a single bad UI call must not break the channel
  }
});
