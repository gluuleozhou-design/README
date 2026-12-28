'use strict';
const { randomUUID } = require('node:crypto');
const { EventEmitter } = require('node:events');
const { EncryptedFile } = require('./encrypted-file');
const { parseConfig, summarize } = require('../vpn/config');
const { VpnError } = require('../vpn/errors');

const TYPES = ['self-hosted', 'remote'];
// What the *user* knows about a remote server. DUO never fills this in itself.
const ACCESS = ['unspecified', 'free', 'paid'];
const HISTORY_LIMIT = 100;

const clean = (s, max) => String(s ?? '').replace(/[\u0000-\u001f\u007f\u2028\u2029]/g, ' ').trim().slice(0, max);

/** Server profiles, including private keys, encrypted at rest. */
class ProfileStore extends EventEmitter {
  constructor(file, cipher) {
    super();
    this.file = new EncryptedFile(file, cipher, () => ({ version: 1, profiles: [], defaultId: null, selectedId: null, history: [] }));
    this.data = this.file.read();
    this.data.history ??= [];
  }

  #commit(next) {
    this.file.write(next); // Throws before memory changes if it cannot be saved.
    this.data = next;
    this.emit('change');
  }

  #edit(fn) {
    const next = structuredClone(this.data);
    const result = fn(next);
    this.#commit(next);
    return result;
  }

  #find(data, id) {
    const p = data.profiles.find((x) => x.id === id);
    if (!p) throw new VpnError('profile_missing');
    return p;
  }

  /** Profiles without key material, safe to hand to the interface. */
  list() {
    return this.data.profiles.map((p) => this.#public(p));
  }

  #public({ config, ...p }) {
    return { ...p, summary: summarize(parseConfig(config)), isDefault: p.id === this.data.defaultId, isSelected: p.id === this.data.selectedId };
  }

  get(id) {
    const p = this.data.profiles.find((x) => x.id === id);
    return p ? this.#public(p) : null;
  }

  /** The full profile text. Main process only. */
  secret(id) {
    return this.#find(this.data, id).config;
  }

  get selectedId() {
    return this.data.selectedId;
  }

  add({ name, type, location, provider, access, config }) {
    parseConfig(config);
    if (!TYPES.includes(type)) throw new TypeError('invalid type');
    const profile = {
      id: randomUUID(),
      name: clean(name, 60) || 'Unnamed server',
      type,
      location: clean(location, 60),
      provider: type === 'remote' ? clean(provider, 60) : '',
      access: type === 'remote' && ACCESS.includes(access) ? access : 'unspecified',
      createdAt: Date.now(),
      lastConnectedAt: null,
      config,
    };
    this.#edit((d) => {
      d.profiles.push(profile);
      d.defaultId ??= profile.id;
      d.selectedId = profile.id;
    });
    return this.get(profile.id);
  }

  update(id, { name, location }) {
    this.#edit((d) => {
      const p = this.#find(d, id);
      if (name !== undefined) p.name = clean(name, 60) || p.name;
      if (location !== undefined) p.location = clean(location, 60);
    });
  }

  remove(id) {
    this.#edit((d) => {
      this.#find(d, id);
      d.profiles = d.profiles.filter((p) => p.id !== id);
      if (d.defaultId === id) d.defaultId = d.profiles[0]?.id ?? null;
      if (d.selectedId === id) d.selectedId = d.defaultId;
    });
  }

  setDefault(id) {
    this.#edit((d) => { this.#find(d, id); d.defaultId = id; });
  }

  select(id) {
    this.#edit((d) => { this.#find(d, id); d.selectedId = id; });
  }

  // --- Local connection history -------------------------------------------

  history() {
    return structuredClone(this.data.history);
  }

  recordConnected(id, at) {
    this.#edit((d) => { this.#find(d, id).lastConnectedAt = at; });
  }

  recordSession(entry) {
    this.#edit((d) => { d.history = [entry, ...d.history].slice(0, HISTORY_LIMIT); });
  }

  clearHistory() {
    this.#edit((d) => {
      d.history = [];
      for (const p of d.profiles) p.lastConnectedAt = null;
    });
  }
}

module.exports = { ProfileStore, TYPES, ACCESS };
