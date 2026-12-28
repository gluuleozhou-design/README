'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { VpnError } = require('../vpn/errors');

/** Replaces a file in one step so a crash can never leave it half written. */
function writeAtomic(file, data) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const tmp = `${file}.${process.pid}.tmp`;
  const fd = fs.openSync(tmp, 'w', 0o600);
  try {
    fs.writeFileSync(fd, data);
    fs.fsyncSync(fd);
  } finally {
    fs.closeSync(fd);
  }
  fs.renameSync(tmp, file);
}

/**
 * A JSON document encrypted with the Windows account's own key (DPAPI, through
 * Electron safeStorage). `cipher` is { isEncryptionAvailable, encryptString,
 * decryptString }.
 */
class EncryptedFile {
  constructor(file, cipher, fallback) {
    this.file = file;
    this.cipher = cipher;
    this.fallback = fallback;
  }

  read() {
    let raw;
    try {
      raw = fs.readFileSync(this.file);
    } catch (e) {
      if (e.code === 'ENOENT') return this.fallback();
      throw e;
    }
    try {
      return JSON.parse(this.cipher.decryptString(raw));
    } catch {
      // Never overwrite data that cannot be read (for example a profile copied
      // from another PC): move it aside and start fresh.
      fs.renameSync(this.file, `${this.file}.unreadable-${Date.now()}`);
      this.recovered = true;
      return this.fallback();
    }
  }

  write(value) {
    if (!this.cipher.isEncryptionAvailable()) throw new VpnError('storage_unavailable');
    writeAtomic(this.file, this.cipher.encryptString(JSON.stringify(value)));
  }
}

module.exports = { EncryptedFile, writeAtomic };
