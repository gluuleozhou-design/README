'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { ProfileStore } = require('../../server-management/profile-store');
const { Settings } = require('../../server-management/settings');

const KEY = 'aGVsbG8gdGhpcyBpcyBhIHRlc3Qga2V5IG5vdCByZWE=';
const CONF = `[Interface]\nPrivateKey = ${KEY}\nAddress = 10.0.0.2/32\n[Peer]\nPublicKey = ${KEY}\nAllowedIPs = 0.0.0.0/0\nEndpoint = 198.51.100.7:51820\n`;
const cipher = {
  on: true,
  isEncryptionAvailable() { return this.on; },
  encryptString: (s) => Buffer.from(s).map((b) => b ^ 0x5a),
  decryptString: (b) => Buffer.from(b).map((x) => x ^ 0x5a).toString(),
};
const dir = () => fs.mkdtempSync(path.join(os.tmpdir(), 'duo-test-'));
const add = (s, o = {}) => s.add({ name: 'Home', type: 'self-hosted', location: 'Attic', config: CONF, ...o });

test('profiles survive a restart, encrypted, and are listed without keys', () => {
  const f = path.join(dir(), 'servers.dat');
  const s = new ProfileStore(f, cipher);
  const p = add(s);
  assert.ok(!fs.readFileSync(f).includes(KEY));
  const again = new ProfileStore(f, cipher);
  assert.equal(again.list()[0].name, 'Home');
  assert.ok(!JSON.stringify(again.list()).includes(KEY));
  assert.equal(again.secret(p.id), CONF);
});

test('default and selection follow add, select and remove', () => {
  const s = new ProfileStore(path.join(dir(), 'x'), cipher);
  const a = add(s); const b = add(s, { name: 'B' });
  assert.equal(s.get(a.id).isDefault, true);
  assert.equal(s.selectedId, b.id);
  s.setDefault(b.id); s.remove(b.id);
  assert.equal(s.get(a.id).isDefault, true);
  assert.equal(s.selectedId, a.id);
  s.remove(a.id);
  assert.equal(s.selectedId, null);
  assert.throws(() => s.select(a.id), { code: 'profile_missing' });
});

test('"free" is only ever what the user said about a remote server', () => {
  const s = new ProfileStore(path.join(dir(), 'x'), cipher);
  assert.equal(add(s, { access: 'free' }).access, 'unspecified');
  assert.equal(add(s, { type: 'remote', provider: 'ACME' }).access, 'unspecified');
  assert.equal(add(s, { type: 'remote', access: 'free' }).access, 'free');
});

test('refuses to store keys without encryption and changes nothing', () => {
  const s = new ProfileStore(path.join(dir(), 'x'), { ...cipher, on: false });
  assert.throws(() => add(s), { code: 'storage_unavailable' });
  assert.equal(s.list().length, 0);
});

test('an unreadable store is set aside, not overwritten', () => {
  const d = dir(); const f = path.join(d, 'servers.dat');
  fs.writeFileSync(f, 'garbage');
  const s = new ProfileStore(f, cipher); add(s);
  assert.equal(s.file.recovered, true);
  const kept = fs.readdirSync(d).find((x) => x.includes('unreadable'));
  assert.equal(fs.readFileSync(path.join(d, kept), 'utf8'), 'garbage');
});

test('clearing history removes every trace of past connections', () => {
  const s = new ProfileStore(path.join(dir(), 'x'), cipher);
  const p = add(s);
  s.recordConnected(p.id, 5); s.recordSession({ name: 'Home', start: 5, end: 6 });
  s.clearHistory();
  assert.equal(s.history().length, 0);
  assert.equal(s.get(p.id).lastConnectedAt, null);
});

test('settings validate, persist and ignore damaged values', () => {
  const f = path.join(dir(), 'settings.json');
  const s = new Settings(f);
  s.set({ killSwitch: true, customDns: ['9.9.9.9'] });
  assert.throws(() => s.set({ killSwitch: 'yes' }), TypeError);
  assert.throws(() => s.set({ customDns: ['127.0.0.1'] }), TypeError);
  assert.throws(() => s.set({ __proto__x: 1 }), TypeError);
  assert.throws(() => s.set({ toString: 1 }), TypeError);
  assert.equal(new Settings(f).get('killSwitch'), true);
  fs.writeFileSync(f, JSON.stringify({ connectionTimeout: 9999, animations: false }));
  const t = new Settings(f);
  assert.equal(t.get('connectionTimeout'), 15);
  assert.equal(t.get('animations'), false);
});
