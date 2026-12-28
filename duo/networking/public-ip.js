'use strict';
const https = require('node:https');
const net = require('node:net');

// Cloudflare's public trace page, addressed by IP so the answer is about one
// address family and does not depend on DNS. It receives nothing except the
// request itself. Users can turn the lookup off in Settings.
const HOSTS = { 4: '1.1.1.1', 6: '2606:4700:4700::1111' };

function lookup(family, { timeout = 5000 } = {}) {
  return new Promise((resolve) => {
    const req = https.get({
      host: HOSTS[family], path: '/cdn-cgi/trace', timeout,
      agent: false, // a kept-alive socket could still belong to the old route
      headers: { 'User-Agent': 'curl/8' },
    }, (res) => {
      let body = '';
      res.setEncoding('utf8');
      res.on('data', (d) => { body += d; if (body.length > 4096) req.destroy(); });
      res.on('end', () => resolve(res.statusCode === 200 ? parseTrace(body, family) : null));
      res.on('error', () => resolve(null));
    });
    req.on('timeout', () => req.destroy());
    req.on('error', () => resolve(null));
    req.on('close', () => resolve(null));
  });
}

function parseTrace(body, family) {
  const get = (k) => new RegExp(`^${k}=(.*)$`, 'm').exec(body)?.[1].trim();
  const ip = get('ip');
  if (net.isIP(ip) !== family) return null;
  const loc = get('loc');
  return { ip, country: /^[A-Z]{2}$/.test(loc) && loc !== 'XX' ? loc : null };
}

module.exports = { lookup, parseTrace };
