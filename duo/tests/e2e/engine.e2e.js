'use strict';
// Exercises the real helper service, WireGuard driver and Windows firewall
// through the app's own connection manager. Windows, elevated.
//   node tests/e2e/engine.e2e.js <duo-testserver.exe>
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const { HelperClient } = require('../../vpn/helper-client');
const { ConnectionManager } = require('../../vpn/connection-manager');
const { createProbe } = require('../../networking/probe');
const { runLeakCheck } = require('../../networking/leak-check');
const { parseConfig, handshakeRequest } = require('../../vpn/config');
const L = require('./lib');

const bin = path.join(__dirname, '..', '..', 'build', 'bin');
const service = path.join(bin, 'duo-service.exe');
const probe = createProbe(path.join(bin, 'duo-probe.exe'));
const r = new L.Runner('engine');
const HIDDEN = 'http://203.0.113.10/'; // exists only behind the VPN

const profiles = {};
const values = { killSwitch: false, ipv6Mode: 'protect', dnsMode: 'profile', customDns: [], autoReconnect: true, connectionTimeout: 10 };
let helper; let m;
function app() {
  helper = new HelperClient();
  m = new ConnectionManager({
    helper, ping: probe.ping, log: (s) => console.log(`      . ${s}`),
    settings: { get: (k) => values[k] },
    profiles: { get: (id) => (profiles[id] ? { id } : null), secret: (id) => profiles[id] },
  });
}
const state = () => m.snapshot().state;
async function connect(id) {
  await m.connect(id);
  const s = m.snapshot();
  assert.equal(s.state, 'connected', JSON.stringify(s.error));
  return s;
}
const install = (client) => execFileSync(service, ['install', '--client', client], { stdio: 'inherit' });

(async () => {
  const phys = L.physical();
  console.log('physical adapter', phys);
  const exe = path.resolve(process.argv[2]);
  const [fullPort, splitPort, deadPort] = await L.freePorts(3);
  const split = new L.Server(exe, { port: splitPort, allowed: '10.66.0.0/24, 203.0.113.0/24', dns: false, token: 'split' });
  const full = new L.Server(exe, { port: fullPort, token: 'full' });
  await Promise.all([split.start(), full.start()]);
  profiles.split = split.conf; profiles.full = full.conf;
  profiles.dead = full.conf.replace(`:${fullPort}`, `:${deadPort}`);

  await r.step('the helper refuses programs that are not DUO', async () => {
    install(path.join(process.env.SystemRoot, 'System32', 'cmd.exe'));
    const c = new HelperClient({ startTimeout: 4000 });
    await assert.rejects(c.ensure());
    assert.equal(c.connected, false);
  });

  await r.step('installs for the DUO app, on demand only', async () => {
    install(process.execPath);
    assert.equal(L.serviceState('DUOHelper'), 'STOPPED');
    app();
  });

  await r.step('handshake test tells a live server from a dead one', async () => {
    const ok = await probe.handshake(handshakeRequest(parseConfig(profiles.split)));
    assert.equal(ok.ok, true, JSON.stringify(ok));
    const bad = await probe.handshake(handshakeRequest(parseConfig(profiles.dead)));
    assert.equal(bad.code, 'no_handshake');
    return `${ok.rttMs} ms`;
  });

  await r.step('split tunnel: private network reachable, everything else untouched', async () => {
    assert.equal(await L.httpGet(HIDDEN, { timeout: 2000 }), null, 'must be unreachable without the VPN');
    const s = await connect('split');
    assert.equal(s.protection.fullTunnel, false);
    assert.equal(s.routing.v4, 'outside');
    assert.match((await L.httpGet(HIDDEN)).body, /^split 10\.66\.0\.2:/);
    assert.equal(await L.tcp('www.microsoft.com', 443), true, 'normal internet must keep working');
  });

  await r.step('statistics and latency come from the tunnel', async () => {
    const before = m.snapshot().stats.rx;
    assert.equal((await L.httpGet(`${HIDDEN}bytes`, { timeout: 20000 })).bytes, 4 << 20);
    const s = await L.eventually(() => { const x = m.snapshot(); return x.latency !== null && x.stats.rx - before > 4e6 && x; }, 20000);
    assert.ok(s, JSON.stringify(m.snapshot()));
    return `latency ${s.latency} ms, rx ${s.stats.rx}`;
  });

  await r.step('the stored configuration is encrypted and private', async () => {
    const f = path.join(bin, 'data', 'DUO.conf.dpapi');
    const raw = fs.readFileSync(f);
    const key = parseConfig(profiles.split).interface.privateKey;
    assert.ok(!raw.includes(key) && !raw.includes(Buffer.from(key, 'utf16le')));
    const acl = L.ps(`(Get-Acl '${path.dirname(f)}').Access | ForEach-Object { $_.IdentityReference.Value }`).split(/\r?\n/).sort();
    assert.deepEqual([...new Set(acl)], ['BUILTIN\\Administrators', 'NT AUTHORITY\\SYSTEM']);
    assert.equal(L.ps("(Get-Service 'WireGuardTunnel$DUO').StartType"), 'Manual');
  });

  await r.step('disconnect removes the adapter, the service and the file', async () => {
    await m.disconnect();
    assert.equal(state(), 'disconnected');
    assert.equal(L.serviceState('WireGuardTunnel$DUO'), 'absent');
    assert.equal(L.ps('@(Get-NetAdapter -Name DUO -ErrorAction SilentlyContinue).Count'), '0');
    assert.deepEqual(fs.readdirSync(path.join(bin, 'data')), []);
    assert.equal(await L.httpGet(HIDDEN, { timeout: 2000 }), null);
  });

  await r.step('full tunnel: internet traffic, IPv6 and DNS all go through the VPN', async () => {
    assert.equal(await L.dnsQuery(phys.dns, phys.ip), true, 'local DNS answers without the VPN');
    const s = await connect('full');
    assert.deepEqual(s.routing, { v4: 'tunnel', v6: 'tunnel' });
    assert.deepEqual([s.protection.killSwitch, s.protection.dnsProtected, s.protection.ipv6], [false, true, 'blocked']);
    assert.match((await L.httpGet(HIDDEN)).body, /^full 10\.66\.0\.2:/);
    assert.equal(await L.dnsQuery('10.66.0.1'), true, 'VPN DNS must answer');
    assert.equal(await L.dnsQuery(phys.dns, phys.ip), false, 'local DNS must be blocked');
    const { address } = await L.dns.lookup(`t${Date.now()}.example.com`);
    assert.equal(address, '203.0.113.10', 'Windows itself must use the VPN DNS');
  });

  await r.step('the leak check agrees', async () => {
    const f = await runLeakCheck({ snapshot: m.snapshot(), before: null, lookup: null, adapters: await probe.adapters() });
    const got = Object.fromEntries(f.map((x) => [x.id, x.status]));
    assert.deepEqual(got, { ipv4: 'pass', ipv6: 'pass', dns: 'pass', kill: 'info' }, JSON.stringify(f));
  });

  await r.step('kill switch: nothing gets out except through the VPN', async () => {
    await m.disconnect();
    assert.equal(await L.tcp('8.8.8.8', 443, { localAddress: phys.ip }), true, 'baseline');
    values.killSwitch = true;
    const s = await connect('full');
    assert.equal(s.protection.killSwitch, true);
    assert.match((await L.httpGet(HIDDEN)).body, /^full/);
    assert.equal(await L.tcp('8.8.8.8', 443, { localAddress: phys.ip }), false, 'traffic bound to the real adapter must be blocked');
    assert.equal(await L.dnsQuery(phys.dns, phys.ip), false);
  });

  await r.step('kill switch: stays shut while the server is down, recovers after', async () => {
    full.stop();
    assert.ok(await L.eventually(() => m.snapshot().phase === 'blocked', 70000), JSON.stringify(m.snapshot()));
    assert.equal(await L.tcp('8.8.8.8', 443, { localAddress: phys.ip }), false);
    assert.equal(await L.tcp('8.8.8.8', 443), false);
    await full.start();
    assert.ok(await L.eventually(() => state() === 'connected', 40000), JSON.stringify(m.snapshot()));
    assert.match((await L.httpGet(HIDDEN)).body, /^full/);
  }, 130000);

  await r.step('disconnecting always gives the internet back', async () => {
    await m.disconnect();
    assert.equal(await L.tcp('8.8.8.8', 443), true);
    assert.equal(await L.dnsQuery(phys.dns, phys.ip), true);
    values.killSwitch = false;
  });

  await r.step('an unreachable server is an error, never "connected"', async () => {
    const seen = []; const f = (s) => seen.push(s.state); m.on('state', f);
    await m.connect('dead');
    m.off('state', f);
    assert.equal(m.snapshot().error?.code, 'no_handshake');
    assert.ok(!seen.includes('connected'));
    assert.equal(L.serviceState('WireGuardTunnel$DUO'), 'absent');
  });

  await r.step('an unknown host name is explained', async () => {
    profiles.nohost = profiles.full.replace(/Endpoint = .*/, 'Endpoint = nothing.invalid:51820');
    await m.connect('nohost');
    assert.equal(m.snapshot().error?.code, 'endpoint_unresolved');
  });

  await r.step('if the tunnel is killed from outside, DUO notices and reconnects', async () => {
    await connect('split');
    execFileSync('sc.exe', ['stop', 'WireGuardTunnel$DUO']);
    assert.ok(await L.eventually(() => state() !== 'connected', 10000));
    assert.ok(await L.eventually(() => state() === 'connected', 30000), JSON.stringify(m.snapshot()));
  });

  await r.step('if DUO crashes, the tunnel is removed and the helper goes away', async () => {
    m.dispose(); helper.close();
    assert.equal(L.serviceState('WireGuardTunnel$DUO'), 'RUNNING');
    assert.ok(await L.eventually(() => L.serviceState('WireGuardTunnel$DUO') === 'absent', 75000, 1000));
    assert.ok(await L.eventually(() => L.serviceState('DUOHelper') === 'STOPPED', 15000, 500));
  }, 100000);

  await r.step('uninstalling leaves nothing behind', async () => {
    app(); await connect('split'); // Uninstall while connected.
    m.dispose();
    execFileSync(service, ['uninstall'], { stdio: 'inherit' });
    assert.equal(L.serviceState('DUOHelper'), 'absent');
    assert.equal(L.serviceState('WireGuardTunnel$DUO'), 'absent');
    assert.equal(fs.existsSync(path.join(bin, 'data')), false);
    assert.equal(fs.existsSync(path.join(process.env.ProgramFiles, 'WireGuard')), false);
    assert.equal(L.serviceState('wireguard'), 'absent', 'driver service');
  });

  split.stop(); full.stop();
  r.finish();
})().catch((e) => { console.error(e); process.exit(1); });
