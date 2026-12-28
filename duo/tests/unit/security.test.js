'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { INVOKE, PUSH, validate } = require('../../main/ipc-contract');
const { redactKeys, redactReport } = require('../../main/logger');
const root = path.join(__dirname, '..', '..');
const ID = '3f2c1a9e-0000-4000-8000-000000000000';

test('the preload exposes exactly the channels the main process validates', () => {
  const src = fs.readFileSync(path.join(root, 'preload', 'index.js'), 'utf8');
  const used = (fn) => [...src.matchAll(new RegExp(`${fn}\\('([^']+)'\\)`, 'g'))].map((m) => m[1]).sort();
  assert.deepEqual(used('call'), Object.keys(INVOKE).sort());
  assert.deepEqual(used('listen'), [...PUSH].sort());
});

test('IPC arguments are validated', () => {
  assert.ok(validate('profiles:remove', [ID]));
  assert.ok(validate('settings:set', [{ killSwitch: true }]));
  assert.ok(validate('profiles:save', [{ token: ID, name: 'x', type: 'remote', location: '', provider: '', access: 'free' }]));
  for (const [c, a] of [
    ['profiles:remove', ['../../x']], ['profiles:remove', []], ['profiles:remove', [ID, 1]], ['vpn:connect', ['calc.exe']],
    ['settings:set', [{ killSwitch: 'on' }]], ['settings:set', [{ evil: 1 }]], ['settings:set', [null]], ['settings:set', [[]]],
    ['app:openLink', ['https://evil.example']], ['app:guide', ['../package.json']], ['app:openLink', ['constructor']],
    ['profiles:importText', ['x'.repeat(70000)]], ['profiles:save', [{ token: ID }]], ['nope', []], ['constructor', []], ['__proto__', []],
    ['profiles:update', [ID, { config: 'x' }]],
  ]) assert.equal(validate(c, a), false, `${c} ${JSON.stringify(a)?.slice(0, 60)}`);
});

test('logs and reports never contain keys, reports hide addresses', () => {
  const key = 'aGVsbG8gdGhpcyBpcyBhIHRlc3Qga2V5IG5vdCByZWE=';
  assert.ok(!redactKeys(`PrivateKey = ${key} and ${key}`).includes(key));
  const r = redactReport(`${key} vpn.home.example 198.51.100.23:51820 192.168.1.4 10.0.0.2 2001:db8:1:2::5 fe80::1:2:3:4 at 12:30:45`, ['vpn.home.example']);
  assert.equal(r, '[key removed] [server] 198.51.x.x:51820 192.168.1.4 10.0.0.2 [ipv6] fe80::1:2:3:4 at 12:30:45');
});

test('the window is locked down', () => {
  const src = fs.readFileSync(path.join(root, 'main', 'window.js'), 'utf8');
  for (const s of ['contextIsolation: true', 'sandbox: true', 'nodeIntegration: false', 'webSecurity: true', "default-src 'none'", "action: 'deny'"]) assert.ok(src.includes(s), s);
  assert.ok(!/unsafe-(inline|eval)/.test(src));
  const html = fs.readFileSync(path.join(root, 'renderer', 'index.html'), 'utf8');
  assert.ok(!/<script(?![^>]*src=)|\son\w+=|\sstyle=/i.test(html), 'no inline script or style');
  for (const f of fs.readdirSync(path.join(root, 'renderer')).filter((x) => x.endsWith('.js'))) {
    assert.ok(!/innerHTML|outerHTML|insertAdjacentHTML|document\.write|eval\(/.test(fs.readFileSync(path.join(root, 'renderer', f), 'utf8')), f);
  }
});

test('no process is ever started through a shell', () => {
  for (const dir of ['main', 'vpn', 'networking', 'server-management']) {
    for (const f of fs.readdirSync(path.join(root, dir)).filter((x) => x.endsWith('.js'))) {
      const src = fs.readFileSync(path.join(root, dir, f), 'utf8');
      assert.ok(!/shell:\s*true|(?<!\.)\bexec\(|execSync|cmd\.exe|powershell/i.test(src), `${dir}/${f}`);
    }
  }
});
