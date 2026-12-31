'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { HelperClient } = require('../../vpn/helper-client');
const { ConnectionManager } = require('../../vpn/connection-manager');
const { VpnError } = require('../../vpn/errors');
const { FakeHelper } = require('./fake-helper');

const fast = { poll: 5, tick: 10, tickHidden: 20, latency: 20, quietIdle: 60, quietBusy: 40, answer: 40, pokeEvery: 15, backoff: [20, 40] };
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

async function setup(t, { settings = {}, running = true, ping = async () => ({ target: '10.0.0.1', rttMs: 7 }), timing = {}, pathMtu } = {}) {
  const fake = new FakeHelper();
  if (running) await fake.listen();
  let starts = 0;
  const helper = new HelperClient({ pipe: fake.path, startTimeout: 500, start: async () => { starts++; await fake.listen(); } });
  const values = { killSwitch: false, ipv6Mode: 'protect', dnsMode: 'profile', customDns: [], autoReconnect: true, connectionTimeout: 0.15, ...settings };
  const known = new Set(['a', 'b']);
  const m = new ConnectionManager({
    helper, ping, pathMtu, timing: { ...fast, ...timing },
    settings: { get: (k) => values[k] },
    profiles: { get: (id) => (known.has(id) ? { id } : null), secret: () => 'CONFIG' },
  });
  const seen = [];
  m.on('state', (s) => { const k = s.phase ? `${s.state}:${s.phase}` : s.state; if (seen.at(-1) !== k) seen.push(k); });
  t.after(() => { m.dispose(); helper.close(); fake.close(); });
  const until = async (f, ms = 2000) => {
    const end = Date.now() + ms;
    while (!f(m.snapshot())) { if (Date.now() > end) assert.fail(`timed out; saw ${seen.join(' > ')}`); await wait(3); }
    return m.snapshot();
  };
  return { fake, helper, m, seen, until, values, known, starts: () => starts };
}

test('connects, reports real counters and latency, disconnects', async (t) => {
  const { m, seen, until, fake } = await setup(t);
  const ended = []; m.on('ended', (e) => ended.push(e));
  await m.connect('a');
  const s = await until((x) => x.state === 'connected' && x.latency !== null && x.stats.rxRate > 0);
  assert.equal(s.latency, 7);
  assert.equal(s.tunnelActive, true);
  assert.equal(s.protection.dnsProtected, true);
  await m.disconnect();
  assert.equal(m.snapshot().state, 'disconnected');
  assert.equal(m.snapshot().stats, null);
  assert.equal(fake.t.state, 'stopped');
  assert.deepEqual(seen, ['connecting:service', 'connecting:tunnel', 'connecting:handshake', 'connected', 'disconnecting', 'disconnected']);
  assert.equal(ended.length, 1);
  assert.equal(ended[0].reason, 'user');
});

test('a lost ping is retried soon, but a server that never answers is not polled', async (t) => {
  let pings = 0;
  const lost = await setup(t, { timing: { latency: 1e6, latencyRetry: 20 }, ping: async () => (++pings < 2 ? null : { target: '10.0.0.1', rttMs: 9 }) });
  await lost.m.connect('a');
  await lost.until((x) => x.latency === 9, 500);

  let silent = 0;
  const { m } = await setup(t, { timing: { latency: 1e6, latencyRetry: 20 }, ping: async () => { silent++; return null; } });
  await m.connect('a');
  await wait(300);
  assert.equal(m.snapshot().latency, null);
  assert.equal(silent, 3, 'one try and two quick retries');
});

test('the packet size is measured before connecting, never through another tunnel', async (t) => {
  const seenBy = []; let found = 1360;
  const { m, fake } = await setup(t, { pathMtu: async (config) => { seenBy.push([config, fake.t.state]); return found; } });
  const sent = () => fake.calls.filter((c) => c.method === 'up').at(-1).params.mtu;
  await m.connect('a');
  assert.equal(sent(), 1360);
  await m.connect('b'); // switching: the first tunnel is still up, so the known value is used
  assert.equal(sent(), 1360);
  assert.deepEqual(seenBy, [['CONFIG', 'stopped']]);
  await m.disconnect();
  found = null; // no answer: leave the choice to WireGuard
  await m.connect('a');
  assert.equal(sent(), 0);
  assert.equal(seenBy.length, 2);
});

test('a failed measurement does not get in the way', async (t) => {
  const { m, fake } = await setup(t, { pathMtu: async () => { throw new Error('x'); } });
  await m.connect('a');
  assert.equal(m.snapshot().state, 'connected');
  assert.equal(fake.calls.find((c) => c.method === 'up').params.mtu, 0);
});

test('starts the service when it is not running', async (t) => {
  const { m, starts } = await setup(t, { running: false });
  await m.connect('a');
  assert.equal(starts(), 1);
  assert.equal(m.snapshot().state, 'connected');
});

test('a running tunnel without a handshake is never called connected', async (t) => {
  const { m, fake, seen } = await setup(t);
  fake.serverAlive = false;
  await m.connect('a');
  const s = m.snapshot();
  assert.equal(s.state, 'error');
  assert.equal(s.error.title, 'Server unreachable');
  assert.ok(!seen.includes('connected'));
  assert.equal(fake.t.state, 'stopped', 'the failed tunnel must be removed');
});

test('engine errors are explained', async (t) => {
  const { m, fake } = await setup(t);
  fake.upError = { code: 'dns_required', message: 'x' };
  await m.connect('a');
  assert.match(m.snapshot().error.title, /kill switch needs a DNS server/);
  await m.connect('nope');
  assert.equal(m.snapshot().error.code, 'profile_missing');
});

test('a missing service is reported as such', async (t) => {
  const { m, helper } = await setup(t, { running: false });
  helper.start = async () => { throw new VpnError('helper_missing'); };
  await m.connect('a');
  assert.equal(m.snapshot().error.code, 'helper_missing');
});

test('cancelling while connecting ends disconnected with no tunnel', async (t) => {
  const { m, fake, until } = await setup(t, { settings: { connectionTimeout: 5 } });
  fake.serverAlive = false;
  const c = m.connect('a');
  await until((s) => s.phase === 'handshake');
  await m.disconnect();
  await c;
  assert.equal(m.snapshot().state, 'disconnected');
  assert.equal(fake.t.state, 'stopped');
});

test('switching servers lands on the new one', async (t) => {
  const { m, fake } = await setup(t);
  await m.connect('a');
  await m.connect('b');
  await wait(50);
  assert.equal(m.snapshot().state, 'connected');
  assert.equal(m.snapshot().profileId, 'b');
  assert.equal(fake.t.tag, 'b');
});

test('an idle but healthy link stays connected', async (t) => {
  const { m, fake } = await setup(t);
  await m.connect('a');
  fake.idle = true;
  const handle = fake.handle.bind(fake);
  fake.handle = (x) => { const r = handle(x); if (x.method === 'poke' && fake.t.state === 'running') fake.t.rx += 32; return r; };
  await wait(400);
  assert.equal(m.snapshot().state, 'connected');
  assert.equal(fake.count('up'), 1);
  assert.ok(fake.count('poke') >= 2);
});

test('reconnects when the server disappears and returns', async (t) => {
  const { m, fake, until } = await setup(t);
  await m.connect('a');
  const { since } = m.snapshot();
  fake.serverAlive = false;
  await until((s) => s.attempt === 1);
  await until((s) => s.phase === 'waiting' && s.retryAt);
  assert.equal(fake.t.state, 'stopped', 'without kill switch the normal connection comes back');
  fake.serverAlive = true;
  const s = await until((x) => x.state === 'connected');
  assert.equal(s.since, since);
});

test('kill switch: the tunnel is kept up while the server is gone', async (t) => {
  const { m, fake, until } = await setup(t, { settings: { killSwitch: true } });
  await m.connect('a');
  fake.serverAlive = false;
  await until((s) => s.phase === 'blocked');
  await wait(80);
  assert.equal(fake.t.state, 'running');
  assert.equal(fake.count('down'), 0, 'dropping the tunnel would expose traffic');
  fake.serverAlive = true;
  await until((s) => s.state === 'connected');
  assert.equal(fake.count('up'), 1);
  await m.disconnect();
  assert.equal(fake.t.state, 'stopped');
});

test('with auto-reconnect off a lost link becomes an error', async (t) => {
  const { m, fake, until, values } = await setup(t, { settings: { autoReconnect: false } });
  await m.connect('a');
  fake.serverAlive = false;
  assert.equal((await until((s) => s.state === 'error')).error.code, 'connection_interrupted');
  assert.equal(fake.t.state, 'stopped');
  values.killSwitch = true; fake.serverAlive = true;
  await m.connect('a');
  fake.serverAlive = false;
  assert.equal((await until((s) => s.state === 'error')).error.code, 'connection_blocked');
  assert.equal(fake.t.state, 'running');
});

test('recovers when the tunnel service dies', async (t) => {
  const { m, fake, until } = await setup(t);
  await m.connect('a');
  fake.t = { state: 'failed', error: { code: 'engine_stopped', message: '' } };
  await until((s) => s.state === 'connected' && fake.count('up') === 2);
});

test('survives a helper restart without dropping the tunnel', async (t) => {
  const { m, fake, until } = await setup(t);
  await m.connect('a');
  fake.drop();
  await wait(60);
  await until((s) => s.state === 'connected');
  assert.equal(fake.count('up'), 1);
});

test('resumes a tunnel after an app restart, removes one it cannot identify', async (t) => {
  const { m, fake, until, helper } = await setup(t);
  fake.handle({ method: 'up', params: { tag: 'b', killSwitch: false } });
  await m.adopt();
  await until((s) => s.state === 'connected');
  assert.equal(m.snapshot().profileId, 'b');
  await m.disconnect();
  fake.handle({ method: 'up', params: { tag: 'deleted', killSwitch: false } });
  await m.adopt();
  assert.equal(fake.t.state, 'stopped');
  assert.equal(helper.connected, true);
});

test('a helper that hangs up at once never counts as connected', async (t) => {
  const { fake, helper } = await setup(t);
  fake.srv.removeAllListeners('connection');
  fake.srv.on('connection', (c) => { c.on('error', () => {}); c.destroy(); });
  helper.start = async () => {};
  await assert.rejects(helper.ensure(), { code: 'helper_unavailable' });
  assert.equal(helper.connected, false);
});
