'use strict';
const dgram = require('node:dgram');
const net = require('node:net');

/** Sends a plain DNS question straight to `server`. True if it answered. */
function dnsAnswers(server, timeout = 1500) {
  return new Promise((resolve) => {
    const s = dgram.createSocket(net.isIP(server) === 6 ? 'udp6' : 'udp4');
    const finish = (v) => { clearTimeout(timer); try { s.close(); } catch { /* closed */ } resolve(v); };
    const timer = setTimeout(() => finish(false), timeout);
    s.on('error', () => finish(false));
    s.on('message', () => finish(true));
    // A query for example.com, type A.
    const q = Buffer.from('d00d01000001000000000000076578616d706c6503636f6d0000010001', 'hex');
    s.send(q, 53, server, (e) => { if (e) finish(false); });
  });
}

/**
 * Checks what is really happening to traffic right now. Each finding is
 * { id, status: 'pass' | 'warn' | 'fail' | 'info', title, detail }.
 */
async function runLeakCheck({ snapshot, before, lookup, adapters, dnsTest = dnsAnswers }) {
  const out = [];
  const add = (id, status, title, detail) => out.push({ id, status, title, detail });
  if (snapshot.state !== 'connected') {
    add('state', 'info', 'Not connected', 'Connect first. There is nothing to check while the VPN is off.');
    return out;
  }
  const { routing, protection } = snapshot;
  if (!protection.fullTunnel) {
    add('split', 'info', 'Split tunnel', 'This profile only sends selected networks through the VPN. All other traffic uses your normal connection by design, so leak checks do not apply.');
    return out;
  }
  const [v4, v6] = await Promise.all([lookup ? lookup(4) : null, lookup ? lookup(6) : null]);

  if (routing?.v4 !== 'tunnel') add('ipv4', 'fail', 'IPv4 traffic is not using the VPN', 'Windows would send internet traffic through another network adapter. Another VPN may be running.');
  else if (v4 && before?.v4 && v4.ip === before.v4) add('ipv4', 'warn', 'IPv4 uses the VPN, but your public address is unchanged', 'That is normal if this PC and your server share the same internet connection. Otherwise, check the server’s configuration.');
  else if (v4) add('ipv4', 'pass', 'IPv4 traffic uses the VPN', `Websites see ${v4.ip}.`);
  else add('ipv4', 'pass', 'IPv4 traffic is routed into the VPN', 'The public address could not be confirmed.');

  if (protection.ipv6 === 'open' && routing?.v6 === 'outside') add('ipv6', 'fail', 'IPv6 traffic bypasses the VPN', 'This profile carries IPv4 only. Set IPv6 to “Prevent leaks” in Settings, under Network, and reconnect.');
  else if (protection.ipv6 === 'blocked' && v6) add('ipv6', 'fail', 'IPv6 traffic bypasses the VPN', `Websites can still see ${v6.ip}.`);
  else if (protection.ipv6 === 'tunnel' && routing?.v6 === 'outside') add('ipv6', 'fail', 'IPv6 traffic bypasses the VPN', 'The profile should carry IPv6, but Windows is using another adapter.');
  else if (protection.ipv6 === 'tunnel') add('ipv6', 'pass', 'IPv6 traffic uses the VPN', v6 ? `Websites see ${v6.ip}.` : 'The public address could not be confirmed.');
  else if (routing?.v6 === 'none') add('ipv6', 'pass', 'No IPv6 connection', 'There is no IPv6 traffic that could leak.');
  else add('ipv6', 'pass', 'IPv6 cannot leak', 'This VPN carries IPv4 only, so DUO is holding back IPv6.');

  if (!protection.dns.length) {
    add('dns', 'fail', 'Website lookups may bypass the VPN', 'The profile has no DNS server, so Windows keeps using the one from your local network. Add one in Settings, under Network.');
  } else {
    // Do not just trust the rule: try to get an answer from the local network.
    const local = [...new Set((adapters ?? []).filter((a) => a.up && a.name !== 'DUO').flatMap((a) => a.dns ?? []))]
      .filter((d) => net.isIP(d) && !protection.dns.includes(d)).slice(0, 4);
    const leaks = (await Promise.all(local.map((d) => dnsTest(d).then((ok) => ok && d)))).filter(Boolean);
    if (leaks.length) add('dns', 'fail', 'Local DNS servers are reachable', `${leaks.join(', ')} answered outside the VPN.`);
    else if (!protection.dnsProtected) add('dns', 'warn', 'Website lookups are not restricted', `The VPN uses ${protection.dns.join(', ')}, but DUO could not block other DNS servers.`);
    else add('dns', 'pass', 'Website lookups use the VPN', `Only ${protection.dns.join(', ')} can be reached. Apps with their own encrypted DNS, such as some browsers, still go through the tunnel.`);
  }

  if (protection.killSwitch) add('kill', 'pass', 'Kill switch is on', 'If the VPN drops, all other traffic stays blocked until it returns or you disconnect.');
  else add('kill', 'info', 'Kill switch is off', 'If the VPN drops, traffic goes back to your normal connection.');
  return out;
}

module.exports = { runLeakCheck, dnsAnswers };
