'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { parseConfig, summarize, decodeConfig, handshakeRequest } = require('../../vpn/config');

const K1 = 'aGVsbG8gdGhpcyBpcyBhIHRlc3Qga2V5IG5vdCByZWE=';
const K2 = 'YW5vdGhlciB0ZXN0IGtleSB0aGF0IGlzIG5vdCByZWE=';
const conf = (o = {}) => `[Interface]
PrivateKey = ${o.priv ?? K1}
Address = 10.8.0.2/24${o.addr ?? ''}
${o.dns ?? 'DNS = 10.8.0.1, home.lan'}
${o.iface ?? ''}
[Peer]
PublicKey = ${K2}
AllowedIPs = ${o.allowed ?? '0.0.0.0/0'}
Endpoint = ${o.endpoint ?? 'vpn.example.com:51820'}
${o.peer ?? ''}`;

test('reads a normal profile', () => {
  const c = parseConfig(conf({ peer: 'PersistentKeepalive = 25' }));
  assert.equal(c.interface.privateKey, K1);
  assert.deepEqual(c.interface.dns, ['10.8.0.1']);
  assert.deepEqual(c.interface.dnsSearch, ['home.lan']);
  assert.equal(c.peers[0].keepalive, 25);
  assert.deepEqual(handshakeRequest(c), { privateKey: K1, publicKey: K2, presharedKey: '', host: 'vpn.example.com', port: 51820 });
});

test('accepts BOM, CRLF, comments, odd case and UTF-16', () => {
  const t = '\uFEFF' + conf().replace('PrivateKey', 'privatekey').replace(/\n/g, '\r\n') + ' # comment';
  assert.equal(parseConfig(t).peers.length, 1);
  const u16 = Buffer.concat([Buffer.from([0xff, 0xfe]), Buffer.from(conf(), 'utf16le')]);
  assert.equal(parseConfig(decodeConfig(u16)).peers.length, 1);
});

test('summary contains no key material', () => {
  const s = JSON.stringify(summarize(parseConfig(conf({ peer: `PresharedKey = ${K1}` }))));
  assert.ok(!s.includes(K1) && !s.includes(K2));
});

test('detects full and split tunnels', () => {
  const s = (allowed) => summarize(parseConfig(conf({ allowed })));
  assert.equal(s('0.0.0.0/0').fullTunnel, true);
  assert.equal(s('0.0.0.0/1, 128.0.0.0/1').fullTunnel, true);
  assert.equal(s('0.0.0.0/1').fullTunnel, false);
  assert.equal(s('192.168.1.0/24').fullTunnel, false);
  assert.equal(s('0.0.0.0/0, ::/0').carriesIPv6, true);
  assert.equal(s('0.0.0.0/0').carriesIPv6, false);
});

test('warns about things that will surprise the user', () => {
  const w = (o) => summarize(parseConfig(conf(o))).warnings.join(' ');
  assert.match(w({ endpoint: '192.168.1.5:51820' }), /private address/);
  assert.match(w({ iface: 'PostUp = calc.exe' }), /never runs commands/);
  assert.match(w({ dns: '' }), /no DNS server/);
  assert.equal(w({}), '');
});

test('explains what is wrong, with the line, and never echoes keys', () => {
  const bad = 'c2VjcmV0LWJ1dC10b28tc2hvcnQ=';
  const cases = [
    ['', /empty/], ['hello world', /does not look like/], ['[Interface]\nPrivateKey = ' + K1, /no Address/],
    [conf({ priv: bad }), /Line 2: PrivateKey is not a valid WireGuard key/],
    [conf({ endpoint: 'vpn.example.com' }), /Endpoint must look like/],
    [conf({ endpoint: 'vpn.example.com:99999' }), /endpoint port/],
    [conf({ endpoint: 'a b.com:1' }), /Endpoint/],
    [conf({ allowed: '10.0.0.0/33' }), /AllowedIPs contains/],
    [conf({ iface: 'Jc = 4' }), /Unknown setting “Jc”/],
    [conf().replace(/Endpoint.*/, ''), /No \[Peer\] has an Endpoint/],
    [conf().split('[Peer]')[0], /\[Peer\] section is missing/],
  ];
  for (const [text, re] of cases) {
    assert.throws(() => parseConfig(text), (e) => { assert.match(e.message, re); assert.ok(!e.message.includes(bad)); return e.code === 'invalid_config'; });
  }
  assert.throws(() => decodeConfig(Buffer.from([0x50, 0x4b, 3, 4, 0xff, 0xfe, 0xfa])), /not a text file/);
  assert.throws(() => decodeConfig(Buffer.alloc(70000, 65)), /too large/);
});
