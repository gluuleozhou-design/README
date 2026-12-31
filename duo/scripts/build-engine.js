'use strict';
// Produces build/bin: DUO's two helper programs, compiled from vpn/engine, and
// the official WireGuard engine, downloaded from wireguard.com and verified
// against pinned hashes. Runs on Windows, and on Linux with `msitools`.
const { execFileSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const root = path.join(__dirname, '..');
const outDir = path.join(root, 'build', 'bin');
const cache = path.join(root, 'build', 'cache');
const { version } = require('../package.json');

const WIREGUARD = {
  version: '1.1.1',
  url: 'https://download.wireguard.com/windows-client/wireguard-amd64-1.1.1.msi',
  msiSha256: '7bfed60ad61b785c914b38b61555a975488e1d3ec472dbfb2fcdf498fca75242',
  exeSha256: '04c71fb1a555a6ace40d3ae9113c90c4829d7ca1d6c903fd20a8d41a0e2bef94',
};

const sha256 = (file) => createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const run = (cmd, args, opts = {}) => execFileSync(cmd, args, { stdio: 'inherit', ...opts });

function buildGo() {
  const cwd = path.join(root, 'vpn', 'engine');
  const env = { ...process.env, GOOS: 'windows', GOARCH: 'amd64', CGO_ENABLED: '0' };
  for (const name of ['duo-service', 'duo-probe']) {
    run('go', ['build', '-trimpath', '-ldflags', `-s -w -X main.version=${version}${process.env.METRICFIX ? ` -X duo/engine/internal/tunnel.metricFix=${process.env.METRICFIX}` : ""}`, '-o', path.join(outDir, `${name}.exe`), `./cmd/${name}`], { cwd, env });
  }
}

function fetchWireGuard() {
  const target = path.join(outDir, 'wireguard.exe');
  if (fs.existsSync(target) && sha256(target) === WIREGUARD.exeSha256) return;
  const msi = path.join(cache, `wireguard-${WIREGUARD.version}.msi`);
  if (!fs.existsSync(msi) || sha256(msi) !== WIREGUARD.msiSha256) {
    run('curl', ['-fsSL', '--retry', '3', '-o', msi, WIREGUARD.url]);
  }
  if (sha256(msi) !== WIREGUARD.msiSha256) throw new Error('The WireGuard download does not match its pinned hash. Refusing to use it.');
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'duo-wg-'));
  // An administrative install only unpacks the files.
  if (process.platform === 'win32') run('msiexec', ['/a', msi, '/qn', `TARGETDIR=${tmp}`]);
  else run('msiextract', ['-C', tmp, msi], { stdio: 'ignore' });
  const found = fs.readdirSync(tmp, { recursive: true }).map(String).find((f) => path.basename(f).toLowerCase() === 'wireguard.exe');
  if (!found) throw new Error('wireguard.exe was not found in the official installer.');
  fs.copyFileSync(path.join(tmp, found), target);
  fs.rmSync(tmp, { recursive: true, force: true });
  if (sha256(target) !== WIREGUARD.exeSha256) {
    fs.rmSync(target);
    throw new Error('wireguard.exe does not match its pinned hash. Refusing to use it.');
  }
}

if (require.main === module) {
  fs.mkdirSync(outDir, { recursive: true });
  fs.mkdirSync(cache, { recursive: true });
  buildGo();
  fetchWireGuard();
  for (const f of fs.readdirSync(outDir)) console.log(`${sha256(path.join(outDir, f))}  ${f}`);
}

module.exports = { WIREGUARD };
