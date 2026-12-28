'use strict';
// Parses wg-quick profiles so DUO can explain problems in plain language and
// show a summary without key material. The privileged helper parses the text
// again with WireGuard's own parser; nothing here is trusted by it.

const net = require('node:net');

const MAX_CONFIG_BYTES = 64 * 1024;
const SCRIPT_KEYS = new Set(['preup', 'postup', 'predown', 'postdown']);

class ConfigError extends Error {
  constructor(message, line) {
    super(line ? `Line ${line}: ${message}` : message);
    this.name = 'ConfigError';
    this.code = 'invalid_config';
  }
}

/** Decodes a profile file: UTF-8 with or without BOM, or UTF-16 with BOM. */
function decodeConfig(buffer) {
  if (buffer.length > MAX_CONFIG_BYTES) throw new ConfigError('The file is too large to be a WireGuard profile.');
  let text;
  if (buffer.length >= 2 && buffer[0] === 0xff && buffer[1] === 0xfe) text = buffer.subarray(2).toString('utf16le');
  else {
    try {
      text = new TextDecoder('utf-8', { fatal: true }).decode(buffer);
    } catch {
      throw new ConfigError('This is not a text file. Choose the .conf file from your WireGuard server or provider.');
    }
  }
  if (text.includes('\0')) throw new ConfigError('This is not a text file. Choose the .conf file from your WireGuard server or provider.');
  return text;
}

function parseKey(value, name, line) {
  // 32 bytes of base64 is always 43 characters plus one "=".
  if (!/^[A-Za-z0-9+/]{42}[AEIMQUYcgkosw048]=$/.test(value)) {
    // The value itself is never echoed: it may be a mistyped private key.
    throw new ConfigError(`${name} is not a valid WireGuard key.`, line);
  }
  return value;
}

function parseInteger(value, min, max, name, line) {
  if (!/^\d+$/.test(value) || Number(value) < min || Number(value) > max) {
    throw new ConfigError(`${name} must be a number from ${min} to ${max}.`, line);
  }
  return Number(value);
}

function parseCidr(value, name, line) {
  const [ip, bits, extra] = value.split('/');
  const family = net.isIP(ip);
  const max = family === 6 ? 128 : 32;
  if (!family || ip.includes('%') || extra !== undefined || (bits !== undefined && (!/^\d{1,3}$/.test(bits) || Number(bits) > max))) {
    throw new ConfigError(`${name} contains “${value.slice(0, 60)}”, which is not an IP address or network.`, line);
  }
  return { ip, bits: bits === undefined ? max : Number(bits), family };
}

function parseEndpoint(value, line) {
  const m = /^(?:\[([0-9A-Fa-f:.]+)\]|([^\s:\[\]]+)):(\d{1,5})$/.exec(value);
  const host = m && (m[1] ?? m[2]);
  const okHost = m && (m[1] ? net.isIP(host) === 6 : net.isIP(host) === 4 || isHostName(host));
  if (!okHost) throw new ConfigError('Endpoint must look like vpn.example.com:51820.', line);
  return { host, port: parseInteger(m[3], 1, 65535, 'The endpoint port', line) };
}

function isHostName(host) {
  if (host.length > 253 || /^[\d.]+$/.test(host)) return false;
  return host.split('.').every((l) => /^[A-Za-z0-9_](?:[A-Za-z0-9_-]{0,61}[A-Za-z0-9_])?$/.test(l));
}

const list = (value) => value.split(',').map((s) => s.trim()).filter(Boolean);

function parseConfig(text) {
  if (typeof text !== 'string' || !text.trim()) throw new ConfigError('The profile is empty.');
  if (Buffer.byteLength(text) > MAX_CONFIG_BYTES) throw new ConfigError('The text is too large to be a WireGuard profile.');

  const iface = { privateKey: null, addresses: [], dns: [], dnsSearch: [], mtu: null, listenPort: null, routesOff: false };
  const peers = [];
  let section = null;
  let peer = null;
  let interfaces = 0;
  let scripts = false;

  text.replace(/^\uFEFF/, '').split(/\r\n|\r|\n/).forEach((raw, i) => {
    const n = i + 1;
    const line = raw.replace(/#.*$/, '').trim();
    if (!line) return;
    const header = /^\[(\w+)\]$/.exec(line);
    if (header) {
      section = header[1].toLowerCase();
      if (section === 'interface') {
        if (++interfaces > 1) throw new ConfigError('There is more than one [Interface] section.', n);
      } else if (section === 'peer') {
        peer = { publicKey: null, presharedKey: null, allowedIPs: [], endpoint: null, keepalive: 0, line: n };
        peers.push(peer);
      } else throw new ConfigError(`Unknown section [${header[1].slice(0, 30)}].`, n);
      return;
    }
    const eq = line.indexOf('=');
    if (!section || eq < 1) throw new ConfigError('This does not look like a WireGuard profile.', n);
    const label = line.slice(0, eq).trim();
    const key = label.toLowerCase();
    const value = line.slice(eq + 1).trim();
    if (!value) throw new ConfigError(`${label.slice(0, 30)} has no value.`, n);

    if (section === 'interface') {
      switch (key) {
        case 'privatekey': iface.privateKey = parseKey(value, 'PrivateKey', n); break;
        case 'address': iface.addresses.push(...list(value).map((v) => parseCidr(v, 'Address', n))); break;
        case 'dns':
          for (const v of list(value)) {
            if (net.isIP(v)) iface.dns.push(v);
            else if (isHostName(v)) iface.dnsSearch.push(v);
            else throw new ConfigError('DNS contains something that is neither an address nor a domain.', n);
          }
          break;
        case 'mtu': iface.mtu = parseInteger(value, 576, 65535, 'MTU', n); break;
        case 'listenport': iface.listenPort = parseInteger(value, 0, 65535, 'ListenPort', n); break;
        case 'table': iface.routesOff = value.toLowerCase() === 'off'; break;
        default:
          if (SCRIPT_KEYS.has(key)) scripts = true;
          else throw new ConfigError(`Unknown setting “${label.slice(0, 30)}”.`, n);
      }
    } else {
      switch (key) {
        case 'publickey': peer.publicKey = parseKey(value, 'PublicKey', n); break;
        case 'presharedkey': peer.presharedKey = parseKey(value, 'PresharedKey', n); break;
        case 'allowedips': peer.allowedIPs.push(...list(value).map((v) => parseCidr(v, 'AllowedIPs', n))); break;
        case 'endpoint': peer.endpoint = parseEndpoint(value, n); break;
        case 'persistentkeepalive':
          peer.keepalive = value.toLowerCase() === 'off' ? 0 : parseInteger(value, 0, 65535, 'PersistentKeepalive', n);
          break;
        default: throw new ConfigError(`Unknown setting “${label.slice(0, 30)}”.`, n);
      }
    }
  });

  if (!interfaces) throw new ConfigError('The [Interface] section is missing.');
  if (!iface.privateKey) throw new ConfigError('The [Interface] section has no PrivateKey.');
  if (!iface.addresses.length) throw new ConfigError('The [Interface] section has no Address.');
  if (!peers.length) throw new ConfigError('The [Peer] section is missing, so there is no server to connect to.');
  for (const p of peers) {
    if (!p.publicKey) throw new ConfigError('This [Peer] has no PublicKey.', p.line);
    if (!p.allowedIPs.length) throw new ConfigError('This [Peer] has no AllowedIPs.', p.line);
  }
  if (!peers.some((p) => p.endpoint)) {
    throw new ConfigError('No [Peer] has an Endpoint. DUO needs your server’s address, for example vpn.example.com:51820.');
  }
  return { interface: iface, peers, scripts };
}

const isDefault = (peers, family) => peers.some((p) => {
  const f = p.allowedIPs.filter((a) => a.family === family);
  return f.some((a) => a.bits === 0) || new Set(f.filter((a) => a.bits === 1).map((a) => a.ip)).size === 2;
});

function isPrivateAddress(host) {
  if (net.isIP(host) === 4) {
    const [a, b] = host.split('.').map(Number);
    return a === 10 || a === 127 || (a === 172 && b >= 16 && b < 32) || (a === 192 && b === 168) || (a === 169 && b === 254) || (a === 100 && b >= 64 && b < 128);
  }
  if (net.isIP(host) === 6) return /^(fe[89ab]|f[cd]|::1$)/i.test(host);
  return /\.(local|lan|home|internal|localdomain)$/i.test(host) || !host.includes('.');
}

/** Everything the interface may know about a profile. Contains no keys. */
function summarize(cfg) {
  const main = cfg.peers.find((p) => p.endpoint);
  const fullTunnel = !cfg.interface.routesOff && isDefault(cfg.peers, 4);
  const carriesIPv6 = !cfg.interface.routesOff && isDefault(cfg.peers, 6);
  const warnings = [];
  if (cfg.scripts) warnings.push('This profile contains commands to run on connect. DUO never runs commands from a profile, so they will be ignored.');
  if (isPrivateAddress(main.endpoint.host)) warnings.push(`The server address ${main.endpoint.host} is a private address. It only works while this PC is on the same network as the server.`);
  if (fullTunnel && !cfg.interface.dns.length) warnings.push('This profile has no DNS server, so website lookups can still go to your local network. You can add one in Settings, under Network.');
  if (fullTunnel && cfg.peers.length > 1) warnings.push('This profile has several peers. The kill switch only works with single-server profiles.');
  return {
    endpoint: main.endpoint.host.includes(':') ? `[${main.endpoint.host}]:${main.endpoint.port}` : `${main.endpoint.host}:${main.endpoint.port}`,
    addresses: cfg.interface.addresses.map((a) => `${a.ip}/${a.bits}`),
    dns: [...cfg.interface.dns],
    routes: [...new Set(cfg.peers.flatMap((p) => p.allowedIPs.map((a) => `${a.ip}/${a.bits}`)))].slice(0, 50),
    fullTunnel,
    carriesIPv6,
    peers: cfg.peers.length,
    warnings,
  };
}

/** The minimum the unprivileged probe needs for a handshake test. */
function handshakeRequest(cfg) {
  const p = cfg.peers.find((x) => x.endpoint);
  return {
    privateKey: cfg.interface.privateKey,
    publicKey: p.publicKey,
    presharedKey: p.presharedKey ?? '',
    host: p.endpoint.host,
    port: p.endpoint.port,
  };
}

module.exports = { parseConfig, decodeConfig, summarize, handshakeRequest, isPrivateAddress, ConfigError, MAX_CONFIG_BYTES };
