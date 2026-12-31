'use strict';
// Measures what DUO itself costs: time to connect, throughput, and the waits
// that a VPN can add. Windows, elevated.
//   node tests/e2e/speed.e2e.js <duo-testserver.exe>
const assert = require('node:assert/strict');
const { execFileSync, spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { HelperClient } = require('../../vpn/helper-client');
const { ConnectionManager } = require('../../vpn/connection-manager');
const { createProbe } = require('../../networking/probe');
const { parseConfig, handshakeRequest } = require('../../vpn/config');
const L = require('./lib');

const bin = path.join(__dirname, '..', '..', 'build', 'bin');
const service = path.join(bin, 'duo-service.exe');
const wireguard = path.join(bin, 'wireguard.exe');
const probe = createProbe(path.join(bin, 'duo-probe.exe'));
const r = new L.Runner('speed');
const WEB = 'http://203.0.113.10/'; // exists only behind the VPN
const profiles = {};
const values = { killSwitch: false, ipv6Mode: 'protect', dnsMode: 'profile', customDns: [], autoReconnect: true, connectionTimeout: 10 };
const helper = new HelperClient();
const m = new ConnectionManager({
  helper, ping: probe.ping, pathMtu: (c) => probe.mtu(handshakeRequest(parseConfig(c)).host), log: (s) => console.log(`      . ${s}`),
  settings: { get: (k) => values[k] },
  profiles: { get: (id) => (profiles[id] ? { id } : null), secret: (id) => profiles[id] },
});
async function connect(id) {
  const t0 = Date.now(); const at = {};
  const f = (s) => { at[s.phase ?? s.state] ??= Date.now() - t0; };
  m.on('state', f); await m.connect(id); m.off('state', f);
  assert.equal(m.snapshot().state, 'connected', JSON.stringify(m.snapshot().error));
  return at;
}
const timed = async (fn) => { const t0 = Date.now(); const v = await fn(); return [Date.now() - t0, v]; };
const mtu = (name) => Number(L.ps(`(Get-NetIPInterface -InterfaceAlias '${name}' -AddressFamily IPv4).NlMtu`));

(async () => {
  const exe = path.resolve(process.argv[2]);
  const [fullPort, narrowPort] = await L.freePorts(2);
  const full = new L.Server(exe, { port: fullPort, token: 'full' });
  // A second way to the same server, through a network that only carries
  // packets of 1420 bytes, like some mobile, DSL and fibre connections.
  const narrow = new L.Server(exe, { port: narrowPort, allowed: '10.77.0.1/32', dns: false, extra: ['-prefix', '10.77.0', '-relay', `51834=127.0.0.1:${fullPort}`] });
  await Promise.all([full.start(), narrow.start()]);
  profiles.full = full.conf;
  profiles.narrow = full.conf.replace(`127.0.0.1:${fullPort}`, '10.77.0.1:51834');
  execFileSync(service, ['install', '--client', process.execPath], { stdio: 'inherit' });

  await r.step('time to connect', async () => {
    const cold = await connect('full'); await m.disconnect();
    const warm = await connect('full');
    if (warm.connected > 2000) { const l = await helper.request('log', { lines: 60 }); console.log([...l.helper.slice(-14), ...l.engine.slice(-45)].join('\n')); }
    return `first ${JSON.stringify(cold)}, again ${JSON.stringify(warm)}`;
  });

  // Windows asks the DNS servers of its highest ranking adapter first. A very
  // fast network card ranks as high as the VPN; here it is put at the top.
  const card = Number(L.ps("(Get-NetRoute -DestinationPrefix '0.0.0.0/0' | Sort-Object { $_.RouteMetric + $_.InterfaceMetric } | Select-Object -First 1).InterfaceIndex"));
  const metric = (alias) => L.ps(`(Get-NetIPInterface -InterfaceAlias '${alias}' -AddressFamily IPv4).InterfaceMetric`);
  for (const [name, set] of [['as it is', '-AutomaticMetric Enabled'], ['at the highest priority', '-InterfaceMetric 1']]) {
    await r.step(`websites open right after connecting, network card ${name}`, async () => {
      await m.disconnect();
      L.ps(`Set-NetIPInterface -InterfaceIndex ${card} -AddressFamily IPv4 ${set}`);
      const { connected } = await connect('full');
      const times = [];
      for (let i = 0; i < 2; i++) {
        const [ms, a] = await timed(() => L.dns.lookup(`a${i}${Date.now()}.example.com`));
        assert.equal(a.address, '203.0.113.10');
        times.push(ms);
      }
      const note = `connect ${connected} ms, lookups ${times.join(' and ')} ms, priority: DUO ${metric('DUO')}, card ${L.ps(`(Get-NetIPInterface -InterfaceIndex ${card} -AddressFamily IPv4).InterfaceMetric`)}`;
      assert.ok(Math.max(...times) < 1000, note);
      return note;
    });
  }
  L.ps(`Set-NetIPInterface -InterfaceIndex ${card} -AddressFamily IPv4 -AutomaticMetric Enabled`);

  await r.step('throughput through the tunnel', async () => {
    const cpu = os.cpus();
    return `${await L.throughput(`${WEB}stream`)} Mbps, tunnel MTU ${mtu('DUO')}, ${cpu.length} x ${cpu[0].model.trim()}`;
  });

  await r.step('websites that also have IPv6 open without waiting', async () => {
    const out = [];
    const [direct] = await timed(() => L.tcp('2606:4700:4700::1111', 80, { timeout: 8000 }));
    out.push(`IPv6 refused after ${direct} ms`);
    for (const [name, cmd, args] of [
      ['curl', 'curl.exe', ['-s', '-m', '30', '-o', 'NUL', '-w', '%{time_total} %{remote_ip}', `http://dual${Date.now()}a.example.com/`]],
      ['curl with IPv6 first', 'curl.exe', ['-s', '-m', '30', '-o', 'NUL', '-w', '%{time_total} %{remote_ip}', '--resolve', 'dual.test:80:[2606:4700:4700::1111],203.0.113.10', 'http://dual.test/']],
    ]) out.push(`${name} ${spawnSync(cmd, args, { encoding: 'utf8' }).stdout}`);
    // Many programs try all addresses in order and wait for each to time out.
    const [slow, ok] = await timed(async () => (await L.tcp('2606:4700:4700::1111', 80, { timeout: 25000 })) || L.tcp('203.0.113.10', 80));
    out.push(`a program trying one after the other ${slow} ms, connected ${ok}`);
    return out.join('; ');
  }, 90000);

  await r.step('a connection that only carries small packets', async () => {
    await m.disconnect();
    const conf = path.join(path.dirname(narrow.confPath), 'narrow.conf');
    fs.writeFileSync(conf, narrow.conf.replace('[Peer]', 'MTU = 1420\n[Peer]'));
    // The outer network is a plain WireGuard tunnel that DUO knows nothing about.
    execFileSync(wireguard, ['/installtunnelservice', conf]);
    assert.ok(await L.eventually(() => L.serviceState('WireGuardTunnel$narrow') === 'RUNNING', 20000));
    await L.wait(1500);
    const at = await connect('narrow');
    const speeds = [];
    for (let i = 0; i < 3; i++) speeds.push(await L.throughput(`${WEB}stream`, { seconds: 4 }));
    return `${speeds.join(', ')} Mbps, tunnel MTU ${mtu('DUO')}, connected after ${at.connected} ms`;
  }, 90000);

  await m.disconnect().catch(() => {});
  spawnSync(wireguard, ['/uninstalltunnelservice', 'narrow']);
  m.dispose(); helper.close();
  await L.wait(1000);
  execFileSync(service, ['uninstall'], { stdio: 'inherit' });
  full.stop(); narrow.stop();
  r.finish();
})().catch((e) => { console.error(e); process.exit(1); });
