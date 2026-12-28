'use strict';
// Speaks the helper's real wire protocol over a local socket so the client and
// state machine can be tested anywhere. Test-only: never part of the app.
const net = require('node:net');
const os = require('node:os');
const path = require('node:path');

class FakeHelper {
  constructor() {
    const name = `duo-fake-${process.pid}-${Math.random().toString(36).slice(2)}`;
    this.path = process.platform === 'win32' ? `\\\\.\\pipe\\${name}` : path.join(os.tmpdir(), `${name}.sock`);
    this.calls = [];
    this.serverAlive = true;
    this.t = { state: 'stopped' };
    this.conns = new Set();
  }

  listen() {
    this.srv = net.createServer((c) => {
      this.conns.add(c);
      c.on('close', () => this.conns.delete(c));
      c.on('error', () => {});
      let buf = '';
      c.on('data', (d) => {
        buf += d;
        let i;
        while ((i = buf.indexOf('\n')) >= 0) {
          const m = JSON.parse(buf.slice(0, i)); buf = buf.slice(i + 1);
          this.calls.push(m);
          Promise.resolve().then(() => this.handle(m)).then(
            (result) => c.write(`${JSON.stringify({ id: m.id, result })}\n`),
            (error) => c.write(`${JSON.stringify({ id: m.id, error })}\n`));
        }
      });
    });
    return new Promise((r) => this.srv.listen(this.path, r));
  }

  drop() { for (const c of this.conns) c.destroy(); }
  close() { this.drop(); this.srv?.close(); }
  count(method) { return this.calls.filter((c) => c.method === method).length; }

  handle(m) {
    switch (m.method) {
      case 'hello': return { version: 'fake', protocol: 1 };
      case 'up':
        if (this.upError) throw this.upError;
        this.t = {
          state: 'running', tag: m.params.tag, startedAt: Date.now(), lastHandshake: 0, rx: 0, tx: 0,
          plan: { fullTunnel: true, killSwitch: m.params.killSwitch, dnsGuard: !m.params.killSwitch, dns: ['10.0.0.1'], ipv6Sinkhole: true, carriesIpv6: false },
          probeTargets: ['10.0.0.1'], routing: { v4: 'tunnel', v6: 'tunnel' },
        };
        return this.status();
      case 'down': this.t = { state: 'stopped' }; return this.status();
      case 'poke': if (this.t.state === 'running') this.t.tx += 1; return true;
      case 'status': return this.status();
      default: throw { code: 'bad_request', message: '' };
    }
  }

  status() {
    if (this.t.state === 'running' && this.serverAlive && !this.idle) {
      this.t.lastHandshake ||= Date.now();
      this.t.rx += 1000; this.t.tx += 100;
    }
    return { lastHandshake: 0, rx: 0, tx: 0, ...this.t, now: Date.now() };
  }
}

module.exports = { FakeHelper };
