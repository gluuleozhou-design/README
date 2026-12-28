'use strict';
// Gathers the licence of everything compiled into or shipped with DUO in
// build/licenses. Electron adds its own and Chromium's next to DUO.exe.
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const { WIREGUARD } = require('./build-engine');

const root = path.join(__dirname, '..');
const out = path.join(root, 'build', 'licenses');
const engine = path.join(root, 'vpn', 'engine');
const go = (...args) => execFileSync('go', args, { cwd: engine, encoding: 'utf8', env: { ...process.env, GOOS: 'windows', GOARCH: 'amd64' } });

fs.rmSync(out, { recursive: true, force: true });
fs.mkdirSync(out, { recursive: true });
const list = [];
const add = (name, version, from, use) => {
  const files = fs.readdirSync(from).filter((f) => /^(licen[sc]e|copying|patents|notice)(\.(txt|md))?$/i.test(f));
  if (!files.length) throw new Error(`No licence found for ${name}`);
  const base = name.replace(/[^\w.-]+/g, '_');
  for (const f of files) {
    const target = `${base}${files.length > 1 ? `-${path.parse(f).name}` : ''}.txt`;
    fs.copyFileSync(path.join(from, f), path.join(out, target));
    fs.chmodSync(path.join(out, target), 0o644);
  }
  list.push(`${name} ${version}\r\n  ${use}`);
};

const modules = go('list', '-deps', '-f', '{{with .Module}}{{.Path}}\t{{.Version}}\t{{.Dir}}{{end}}', './cmd/duo-service', './cmd/duo-probe');
for (const line of [...new Set(modules.split(/\r?\n/).filter(Boolean))].sort()) {
  const [name, version, dir] = line.split('\t');
  if (version) add(name, version, dir, 'Compiled into duo-service.exe or duo-probe.exe.');
}
add('Go', go('env', 'GOVERSION').trim(), go('env', 'GOROOT').trim(), 'Standard library and runtime of duo-service.exe and duo-probe.exe.');
add('Inter', 'variable, Latin', path.join(root, 'renderer', 'fonts'), 'Typeface used by the interface.');
fs.writeFileSync(path.join(out, 'README.txt'), [
  'Third-party software in DUO', '',
  `WireGuard for Windows ${WIREGUARD.version}`,
  '  resources\\bin\\wireguard.exe is the official program, unmodified and signed',
  '  by WireGuard LLC. It contains the WireGuardNT driver. Licence:',
  '  golang.zx2c4.com_wireguard_windows.txt. Source: https://git.zx2c4.com/wireguard-windows',
  '', 'Electron, Chromium and Node.js',
  '  See LICENSE.electron.txt and LICENSES.chromium.html next to DUO.exe.',
  '', ...list.flatMap((l) => [l, '']),
].join('\r\n'));
console.log(`${fs.readdirSync(out).length} licence files`);
