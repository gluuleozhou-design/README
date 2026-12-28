'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { parseTrace } = require('../../networking/public-ip');
const { runLeakCheck } = require('../../networking/leak-check');

test('public address parsing rejects anything unexpected', () => {
  assert.deepEqual(parseTrace('fl=1\nip=203.0.113.9\nloc=DE\n', 4), { ip: '203.0.113.9', country: 'DE' });
  assert.equal(parseTrace('ip=2001:db8::1', 4), null);
  assert.equal(parseTrace('<html>login</html>', 4), null);
});

const snap = (o = {}) => ({
  state: 'connected', routing: { v4: 'tunnel', v6: 'tunnel', ...o.routing },
  protection: { fullTunnel: true, killSwitch: false, dns: ['10.0.0.1'], dnsProtected: true, ipv6: 'blocked', ...o.protection },
});
const check = (o = {}) => runLeakCheck({
  snapshot: snap(o), before: { v4: '198.51.100.1' }, lookup: async (f) => (f === 4 ? { ip: o.ip4 ?? '203.0.113.9' } : o.ip6 ? { ip: o.ip6 } : null),
  adapters: [{ name: 'Ethernet', up: true, dns: ['192.168.1.1'] }, { name: 'DUO', up: true, dns: ['10.0.0.1'] }],
  dnsTest: async (d) => { assert.equal(d, '192.168.1.1'); return Boolean(o.dnsAnswers); },
}).then((r) => Object.fromEntries(r.map((x) => [x.id, x.status])));

test('a healthy tunnel passes', async () => {
  assert.deepEqual(await check(), { ipv4: 'pass', ipv6: 'pass', dns: 'pass', kill: 'info' });
});
test('each kind of leak is caught', async () => {
  assert.equal((await check({ routing: { v4: 'outside' } })).ipv4, 'fail');
  assert.equal((await check({ ip4: '198.51.100.1' })).ipv4, 'warn');
  assert.equal((await check({ ip6: '2001:db8::1' })).ipv6, 'fail');
  assert.equal((await check({ routing: { v6: 'outside' }, protection: { ipv6: 'open' } })).ipv6, 'fail');
  assert.equal((await check({ dnsAnswers: true })).dns, 'fail');
  assert.equal((await check({ protection: { dns: [] } })).dns, 'fail');
});
test('split tunnels and disconnected state give no false alarms', async () => {
  assert.deepEqual(await check({ protection: { fullTunnel: false } }), { split: 'info' });
});
