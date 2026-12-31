# How DUO works

## Parts

```
DUO.exe (your account)                         duo-service.exe (Windows service)
  interface  <- preload ->  main process  <- named pipe ->  tunnel control
  sandboxed                 profiles, state                 starts wireguard.exe
                                |
                            duo-probe.exe (your account): ping, handshake test
```

- **The interface** is a sandboxed page without access to Node.js, files or the network. It can call only the functions listed in `main/ipc-contract.js`, and the main process checks the sender and every argument.
- **The service** (`DUOHelper`) is the only part with system rights. It starts when DUO needs it and exits after a minute without work. It understands six fixed requests, never runs a command it was sent, and accepts a connection only from the installed `DUO.exe`.
- **The engine** is the official, signed `wireguard.exe`. DUO contains no cryptography of its own and does not change WireGuard.

## What "Protected" means

DUO distinguishes three things and shows them separately:

1. The app is open.
2. A tunnel exists. This alone proves nothing.
3. The server has answered with a valid WireGuard handshake, and Windows sends internet traffic into the tunnel.

Only the third is shown as "Protected". If a profile covers just some networks, DUO says "Connected" and "Selected networks" instead. While connected, DUO keeps checking that the server still answers.

Numbers come from the engine (download, upload), an ICMP ping through the tunnel or the handshake (ping) and Cloudflare's address lookup (public IP). A value that cannot be measured is shown as `--` or "Unavailable".

## Leaks

- **DNS.** When all traffic uses the VPN, Windows firewall rules block DNS to any server other than the VPN's.
- **IPv6.** Many servers carry only IPv4. DUO then routes IPv6 into the tunnel, where it ends, instead of letting it bypass the VPN. "Follow the profile" in Settings turns this off.
- **Checking.** Diagnostics has a leak check that looks at the real routes, compares public addresses and tries a DNS query outside the tunnel.

## Speed

The traffic itself is handled by WireGuard's own driver in the Windows kernel. DUO is not in its path, so it cannot slow it down, and there is no switch in DUO that would make it faster. What DUO does take care of:

- **Packet size.** While the service starts, `duo-probe mtu` sends pings of different sizes that may not be split up. If the way to the server cannot carry WireGuard's default size, as with some mobile and fibre connections, the tunnel gets the largest size that fits. Otherwise WireGuard keeps its own choice. When switching servers the last measurement is used, because the pings would go through the old tunnel.
- **Website lookups.** The VPN adapter gets the highest priority in Windows. Otherwise a very fast network card can rank as high, and Windows first asks DNS servers that DUO blocks, which delays every lookup by twelve seconds.
- **IPv6.** When the server carries only IPv4, programs that try IPv6 first are refused at once, instead of waiting for a time-out.

`tests/e2e/speed.e2e.js` measures all of this on Windows.

## Kill switch

Off by default. When it is on, WireGuard's own firewall rules block everything outside the tunnel, including local devices, for as long as the tunnel exists. That also holds when the server disappears or DUO crashes.

The rules belong to the running tunnel process and are never stored in Windows. They are gone when you disconnect, quit or uninstall DUO, and after a restart. Without the kill switch, a tunnel left behind by a crash is removed after 45 seconds.

## Your data

| What | Where | Protection |
|---|---|---|
| Profiles, private keys, history | `%APPDATA%\DUO\servers.dat` | Encrypted with your Windows account (DPAPI) |
| Settings | `%APPDATA%\DUO\settings.json` | Contains nothing secret |
| Log | `%APPDATA%\DUO\logs` | Keys are removed before writing |
| Profile of the active tunnel | `data` in the service's folder | Encrypted, readable by Windows and administrators only, deleted on disconnect |

DUO contacts only your VPN server and, for the public IP display, Cloudflare at 1.1.1.1. The lookup can be turned off under Settings, Privacy.

DPAPI protects against other users and against copying the file to another PC. It cannot protect against malicious software that already runs under your own account.

DUO hides your address from websites and your traffic from the network you are on. It does not make you anonymous: the server's operator can see which services you connect to, and websites can recognise you in other ways.
