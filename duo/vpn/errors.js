'use strict';
// Every failure the user can meet, in words. Codes come from the helper
// service, the probe and the app itself.

const MESSAGES = {
  invalid_config: ['Invalid WireGuard configuration', 'WireGuard could not read this profile. Import it again from your server or provider.'],
  permission_denied: ['Administrative permissions required', 'Windows did not allow DUO to start its VPN service. Run DUO-Setup.exe again to repair the installation.'],
  helper_missing: ['VPN service unavailable', 'DUO’s VPN service is not installed. Run DUO-Setup.exe again to repair the installation.'],
  helper_disabled: ['VPN service unavailable', 'DUO’s VPN service has been disabled in Windows. Enable “DUO VPN Helper” in Services, or run DUO-Setup.exe again.'],
  helper_unavailable: ['VPN service unavailable', 'DUO’s VPN service did not respond. Try again. If it keeps happening, open Diagnostics.'],
  helper_busy: ['VPN service in use', 'Another signed-in Windows user is using DUO. Ask them to quit DUO, then try again.'],
  engine_failed: ['VPN service unavailable', 'WireGuard could not start the tunnel. Diagnostics has the technical details.'],
  engine_timeout: ['VPN service unavailable', 'WireGuard took too long to start the tunnel. Try again.'],
  engine_stopped: ['Connection interrupted', 'The WireGuard tunnel stopped unexpectedly. Your traffic is no longer protected.'],
  adapter_failed: ['Network interface unavailable', 'WireGuard could not set up its network adapter. Restart Windows and try again.'],
  firewall_failed: ['Unable to protect the connection', 'Windows did not accept the firewall rules DUO needs, so DUO did not connect. Check that the Base Filtering Engine service is running.'],
  endpoint_unresolved: ['Server unreachable', 'The server’s address could not be found. Check your internet connection and the address in the profile.'],
  no_handshake: ['Server unreachable', 'The server did not answer. It may be offline, a firewall or router may be blocking its UDP port, or the keys may not match.'],
  network_unavailable: ['Unable to connect to server', 'This PC does not seem to have a working network connection.'],
  dns_required: ['The kill switch needs a DNS server', 'This profile has no DNS server, so the kill switch would block every website lookup. Add one in Settings, under Network, or turn the kill switch off.'],
  kill_switch_unsupported: ['Kill switch not available for this profile', 'The kill switch only works with profiles that have a single server. Turn it off in Settings to use this profile.'],
  connection_interrupted: ['Connection interrupted', 'The server stopped answering, so DUO disconnected. Your traffic is no longer protected.'],
  connection_blocked: ['Connection interrupted', 'The server stopped answering. The kill switch is blocking all other traffic. Disconnect to use the internet without the VPN.'],
  stop_failed: ['Could not disconnect', 'Windows did not stop the WireGuard tunnel. Try again, or restart the PC to clear it.'],
  profile_missing: ['No server selected', 'Add or choose a server first.'],
  storage_unavailable: ['Could not save securely', 'Windows data protection is not available for this account, so DUO will not store private keys.'],
  not_windows: ['VPN service unavailable', 'DUO’s VPN engine only runs on Windows.'],
  unknown: ['Something went wrong', 'An unexpected error occurred. Diagnostics has the technical details.'],
};

class VpnError extends Error {
  constructor(code, technical) {
    super(technical || code);
    this.name = 'VpnError';
    this.code = code;
  }
}

function describe(err) {
  const code = err && MESSAGES[err.code] ? err.code : 'unknown';
  const [title, detail] = MESSAGES[code];
  return { code, title, detail };
}

module.exports = { VpnError, describe, MESSAGES };
