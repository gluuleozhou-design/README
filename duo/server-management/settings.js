'use strict';
const fs = require('node:fs');
const net = require('node:net');
const { EventEmitter } = require('node:events');
const { writeAtomic } = require('./encrypted-file');

const bool = (v) => typeof v === 'boolean';
const usableIp = (v) => net.isIP(v) !== 0 && !v.includes('%') && !/^(0\.0\.0\.0|127\.|22[4-9]\.|23\d\.|::1?$|ff)/i.test(v);

const SCHEMA = {
  launchAtStartup: [false, bool],
  minimizeToTray: [true, bool],
  startMinimized: [false, bool],
  autoReconnect: [true, bool],
  dnsMode: ['profile', (v) => v === 'profile' || v === 'custom'],
  customDns: [[], (v) => Array.isArray(v) && v.length <= 4 && v.every((x) => typeof x === 'string' && usableIp(x))],
  ipv6Mode: ['protect', (v) => v === 'protect' || v === 'profile'],
  killSwitch: [false, bool],
  connectionTimeout: [15, (v) => Number.isInteger(v) && v >= 5 && v <= 60],
  animations: [true, bool],
  history: [true, bool],
  publicIpLookup: [true, bool],
};

class Settings extends EventEmitter {
  constructor(file) {
    super();
    this.file = file;
    let saved = {};
    try {
      saved = JSON.parse(fs.readFileSync(file, 'utf8'));
    } catch { /* first run or damaged file: use defaults */ }
    this.values = {};
    for (const [k, [def, ok]] of Object.entries(SCHEMA)) {
      this.values[k] = saved && Object.hasOwn(saved, k) && ok(saved[k]) ? saved[k] : structuredClone(def);
    }
  }

  get(key) { return this.values[key]; }
  all() { return structuredClone(this.values); }

  set(patch) {
    for (const [k, v] of Object.entries(patch)) {
      if (!Object.hasOwn(SCHEMA, k) || !SCHEMA[k][1](v)) throw new TypeError(`invalid setting ${k}`);
    }
    const next = { ...this.values, ...structuredClone(patch) };
    writeAtomic(this.file, JSON.stringify(next, null, 2));
    this.values = next;
    this.emit('change', Object.keys(patch));
  }
}

module.exports = { Settings, SCHEMA };
