'use strict';
const fs = require('node:fs');
const path = require('node:path');

const KEY = /[A-Za-z0-9+/]{42}[AEIMQUYcgkosw048]=/g;

/** Removes anything that looks like a WireGuard key, and the user's home path. */
function redactKeys(text) {
  const home = process.env.USERPROFILE || process.env.HOME;
  let s = String(text).replace(KEY, '[key removed]');
  if (home && home.length > 3) s = s.split(home).join('%USERPROFILE%');
  return s;
}

/** For reports that leave this PC: also hides addresses and server names. */
function redactReport(text, names = []) {
  let s = redactKeys(text);
  for (const n of names.filter((x) => x && x.length > 3).sort((a, b) => b.length - a.length)) s = s.split(n).join('[server]');
  return s
    .replace(/\b(\d{1,3})\.(\d{1,3})\.\d{1,3}\.\d{1,3}\b/g, (m, a, b) => (/^(10|127|0)$/.test(a) || (a === '192' && b === '168') ? m : `${a}.${b}.x.x`))
    // Contains "::" or all eight groups, so clock times are left alone.
    .replace(/(?<![\w:])(?=[0-9a-f:]*::|(?:[0-9a-f]+:){7})[0-9a-f:]{3,}(?![\w:])/gi, (m) => (/^f[cde]/i.test(m) ? m : '[ipv6]'));
}

/** Small rotating log. Every line is redacted before it touches the disk. */
class Logger {
  constructor(file, limit = 512 * 1024) {
    this.file = file;
    this.limit = limit;
    fs.mkdirSync(path.dirname(file), { recursive: true });
  }

  write(line) {
    const text = `${new Date().toISOString()} ${redactKeys(line).replace(/[\r\n]+/g, ' ')}\n`;
    try {
      if (fs.existsSync(this.file) && fs.statSync(this.file).size > this.limit) fs.renameSync(this.file, `${this.file}.1`);
      fs.appendFileSync(this.file, text);
    } catch { /* A full disk must not take the VPN down. */ }
  }

  tail(lines = 200) {
    try {
      return fs.readFileSync(this.file, 'utf8').trimEnd().split('\n').slice(-lines);
    } catch {
      return [];
    }
  }
}

module.exports = { Logger, redactKeys, redactReport };
