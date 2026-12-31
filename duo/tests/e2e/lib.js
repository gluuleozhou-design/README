'use strict';
// Shared pieces for the Windows end-to-end tests. Nothing here is simulated:
// a real WireGuard server runs on this machine and real traffic is measured.
const { spawn, execFileSync, spawnSync } = require('node:child_process');
const dgram = require('node:dgram');
const dns = require('node:dns/promises');
const fs = require('node:fs');
const http = require('node:http');
const net = require('node:net');
const os = require('node:os');
const path = require('node:path');

const wait = (ms) => new Promise((r) => setTimeout(r, ms));

class Runner {
  constructor(name) { this.name = name; this.results = []; }

  async step(title, fn, ms = 60000) {
    const t0 = Date.now();
    let timer;
    try {
      const note = await Promise.race([
        fn(),
        new Promise((_, no) => { timer = setTimeout(() => no(new Error(`timed out after ${ms} ms`)), ms); }),
      ]);
      this.results.push({ ok: true, title });
      console.log(`PASS  ${title} (${((Date.now() - t0) / 1000).toFixed(1)}s)${note ? `  [${note}]` : ''}`);
      return true;
    } catch (e) {
      this.results.push({ ok: false, title });
      console.log(`FAIL  ${title} (${((Date.now() - t0) / 1000).toFixed(1)}s)\n      ${String(e.stack || e).split('\n').slice(0, 5).join('\n      ')}`);
      return false;
    } finally {
      clearTimeout(timer);
    }
  }

  finish() {
    const bad = this.results.filter((r) => !r.ok);
    console.log(`\n${this.name}: ${this.results.length - bad.length} passed, ${bad.length} failed`);
    process.exit(bad.length ? 1 : 0);
  }
}

/** UDP ports nothing uses. Windows reserves ranges for itself, different on every machine. */
async function freePorts(count) {
  const free = (port, type) => new Promise((resolve) => {
    const s = dgram.createSocket({ type, ipv6Only: type === 'udp6' });
    s.on('error', (e) => { s.close(); resolve(!['EADDRINUSE', 'EACCES'].includes(e.code)); });
    s.bind(port, () => s.close(() => resolve(true)));
  });
  const ports = [];
  for (let port = 21820; ports.length < count && port < 45000; port += 97) {
    if (await free(port, 'udp4') && await free(port, 'udp6')) ports.push(port);
  }
  if (ports.length < count) throw new Error('no free UDP ports');
  return ports;
}

/** A restartable WireGuard server on this machine. */
class Server {
  constructor(exe, { port, allowed = '0.0.0.0/0', token = 'duo', dns: withDns = true, host = '127.0.0.1', extra = [] } = {}) {
    const d = fs.mkdtempSync(path.join(os.tmpdir(), 'duo-e2e-'));
    Object.assign(this, { exe, token, confPath: path.join(d, 'client.conf') });
    this.args = ['-port', port, '-host', host, '-allowed', allowed, `-dns=${withDns}`, '-token', token, '-state', path.join(d, 'state'), '-client-config', this.confPath, ...extra].map(String);
  }

  start() {
    this.proc = spawn(this.exe, this.args, { stdio: ['ignore', 'pipe', 'inherit'] });
    return new Promise((resolve, reject) => {
      this.proc.stdout.on('data', (b) => { if (String(b).includes('ready')) resolve(); });
      this.proc.on('exit', () => reject(new Error('test server exited')));
    });
  }

  stop() { this.proc?.kill(); this.proc = null; }
  get conf() { return fs.readFileSync(this.confPath, 'utf8'); }
}

function httpGet(url, { timeout = 5000, localAddress } = {}) {
  return new Promise((resolve) => {
    const req = http.get(url, { timeout, localAddress, agent: false }, (res) => {
      let n = 0; let body = '';
      res.on('data', (b) => { n += b.length; if (body.length < 200) body += b; });
      res.on('end', () => resolve({ body, bytes: n }));
    });
    req.on('timeout', () => req.destroy());
    req.on('error', () => resolve(null));
  });
}

function tcp(host, port, { localAddress, timeout = 4000 } = {}) {
  return new Promise((resolve) => {
    const s = net.connect({ host, port, localAddress });
    const end = (v) => { s.destroy(); resolve(v); };
    s.setTimeout(timeout, () => end(false));
    s.on('connect', () => end(true));
    s.on('error', () => end(false));
  });
}

function dnsQuery(server, localAddress, timeout = 2500) {
  return new Promise((resolve) => {
    const s = dgram.createSocket('udp4');
    const t = setTimeout(() => end(false), timeout);
    const end = (v) => { clearTimeout(t); try { s.close(); } catch { /* closed */ } resolve(v); };
    s.on('error', () => end(false));
    s.on('message', () => end(true));
    s.bind(0, localAddress, () => {
      s.send(Buffer.from('d00d01000001000000000000076578616d706c6503636f6d0000010001', 'hex'), 53, server, (e) => e && end(false));
    });
  });
}

// CI starts us from PowerShell 7, whose module path breaks Windows PowerShell.
const env = Object.fromEntries(Object.entries(process.env).filter(([k]) => k.toLowerCase() !== 'psmodulepath'));
const ps = (script) => execFileSync('powershell', ['-NoProfile', '-NonInteractive', '-Command', script], { encoding: 'utf8', env }).trim();
const serviceState = (name) => {
  const r = spawnSync('sc.exe', ['query', name], { encoding: 'utf8' });
  return r.status === 1060 ? 'absent' : /STATE\s+:\s+\d+\s+(\w+)/.exec(r.stdout)?.[1] ?? `error ${r.status}`;
};

/** The real network adapter of this machine, as it is without a VPN. */
function physical() {
  const [ip, server] = ps(`$r = Get-NetRoute -DestinationPrefix '0.0.0.0/0' | Sort-Object { $_.RouteMetric + $_.InterfaceMetric } | Select-Object -First 1
    $a = (Get-NetIPAddress -InterfaceIndex $r.InterfaceIndex -AddressFamily IPv4 | Select-Object -First 1).IPAddress
    $d = (Get-DnsClientServerAddress -InterfaceIndex $r.InterfaceIndex -AddressFamily IPv4).ServerAddresses[0]
    "$a $d"`).split(/\s+/);
  return { ip, dns: server };
}

/** Mbps over several connections at once, ignoring the first second. */
function throughput(url, { streams = 4, seconds = 5 } = {}) {
  return new Promise((resolve) => {
    let n = 0; const reqs = [];
    for (let i = 0; i < streams; i++) {
      const q = http.get(url, { agent: false }, (res) => res.on('data', (b) => { n += b.length; }).on('error', () => {}));
      q.on('error', () => {});
      reqs.push(q);
    }
    setTimeout(() => {
      n = 0; const t0 = Date.now();
      setTimeout(() => { const mbps = (n * 8) / 1e3 / (Date.now() - t0); for (const q of reqs) q.destroy(); resolve(Math.round(mbps)); }, seconds * 1000);
    }, 1000);
  });
}

async function eventually(fn, ms, every = 250) {
  const end = Date.now() + ms;
  for (;;) {
    const v = await fn();
    if (v) return v;
    if (Date.now() > end) return v;
    await wait(every);
  }
}

module.exports = {
  freePorts, Runner, Server, httpGet, tcp, dnsQuery, ps, serviceState, physical, throughput, eventually, wait, dns };
