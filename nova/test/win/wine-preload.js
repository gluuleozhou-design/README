'use strict';
// TEST ONLY (node -r): see wine-shim.c. Requires NOVA_WINE_SHIM=<path to dll>.
const koffi = require('koffi');
const load = koffi.load;
const SHIMMED = /\b(SendInput|WindowFromPoint|GetForegroundWindow|GetWindowTextW)\(/;
koffi.load = (name, ...rest) => {
  const lib = load(name, ...rest);
  if (!/user32/i.test(name)) return lib;
  const shim = load(process.env.NOVA_WINE_SHIM);
  return { func: (proto) => (SHIMMED.test(proto) ? shim.func(proto.replace(SHIMMED, 's_$1(')) : lib.func(proto)) };
};
