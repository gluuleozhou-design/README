'use strict';
const { spawn } = require('node:child_process');

/** Runs the unprivileged duo-probe helper and returns its single JSON reply. */
function createProbe(exe) {
  function run(args, input, timeout) {
    return new Promise((resolve) => {
      const fail = (code) => resolve({ ok: false, code });
      let child;
      try {
        child = spawn(exe, args, { windowsHide: true, stdio: ['pipe', 'pipe', 'ignore'], timeout });
      } catch {
        fail('unavailable');
        return;
      }
      let out = '';
      child.stdout.setEncoding('utf8');
      child.stdout.on('data', (d) => { if (out.length < 256 * 1024) out += d; });
      child.stdin.on('error', () => {});
      child.on('error', () => fail('unavailable'));
      child.on('close', () => {
        try { resolve(JSON.parse(out)); } catch { fail('unavailable'); }
      });
      child.stdin.end(input ?? '');
    });
  }

  return {
    /** First of `targets` to answer an ICMP echo, or null. */
    async ping(targets) {
      const r = await run(['ping', ...targets], null, 4000);
      return r.ok ? { target: r.target, rttMs: r.rttMs } : null;
    },
    /** A real WireGuard handshake. Keys travel over stdin, never on the command line. */
    handshake: (request) => run(['handshake'], JSON.stringify(request), 12000),
    async adapters() {
      const r = await run(['adapters'], null, 5000);
      return r.ok ? r.adapters : null;
    },
  };
}

module.exports = { createProbe };
