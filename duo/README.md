# DUO

A personal VPN app for Windows 10 and 11 (64-bit). DUO connects this PC to WireGuard servers: your own, or ones you have been given access to. It has no account, no analytics and no servers of its own.

- [Set up your own server](docs/self-hosting.md)
- [Use a remote server](docs/remote-servers.md)
- [How DUO works and protects your data](docs/design.md)

## Install

Run `DUO-Setup.exe`. Windows asks for administrator permission once, because Setup adds a small VPN service; DUO itself never runs as administrator. The WireGuard engine is included, so there is nothing else to install.

The installer is not code-signed yet, so Windows SmartScreen shows "Windows protected your PC". Choose **More info**, then **Run anyway**. Signing needs a certificate issued to the publisher (see [Signing](#signing)).

DUO needs a server to connect to. Without one, it can only show your current status.

To remove DUO, use Windows Settings, Apps. This disconnects, removes the service, driver and shortcuts, and asks whether to delete your saved servers too.

## Build

Needs Node.js 22 or newer and Go 1.26 or newer, on Windows.

```
npm ci
npm test          # unit tests
npm run dist      # writes dist/DUO-Setup.exe
npm start         # runs the interface from source; connecting needs the installed app
```

`npm run dist` compiles the two helper programs, downloads the official WireGuard for Windows package, checks both the package and `wireguard.exe` against pinned SHA-256 hashes, collects licences, and packages everything.

## Test

| Test | What it covers |
|---|---|
| `npm test` | Profile parsing, storage, connection state machine, network checks, IPC rules |
| `go test ./...` in `vpn/engine` | Routing, DNS and kill switch policy, helper protocol |
| `tests/e2e/engine.e2e.js` | The real service, WireGuard driver and firewall on Windows, against a live WireGuard server |
| `tests/e2e/speed.e2e.js` | Time to connect, website lookups, throughput, IPv6 and small-packet networks, on Windows |
| `tests/e2e/app.e2e.js` | `DUO-Setup.exe` itself: install, drive the app's window, measure traffic, update, uninstall |

The end-to-end tests change network settings and must run as administrator on a machine you can spare. GitHub Actions runs all five on every push (`.github/workflows/duo.yml`) and keeps the installer and screenshots as artifacts.

## Layout

| Folder | Contents |
|---|---|
| `main/` | Electron main process: window, tray, IPC contract, logging |
| `preload/` | The only bridge between the interface and the main process |
| `renderer/` | The interface: plain HTML, CSS and JavaScript |
| `vpn/` | Profile parser, connection manager, client for the helper service |
| `vpn/engine/` | Go sources of `duo-service.exe` and `duo-probe.exe` |
| `networking/` | Ping and handshake tests, public address, leak check |
| `server-management/` | Encrypted profile store, settings |
| `installer/` | Additions to the electron-builder NSIS installer |
| `scripts/` | Engine build, licences, icons |
| `assets/` | Logo, app and tray icons |

## Versions

| Component | Version | Source |
|---|---|---|
| WireGuard for Windows | 1.1.1 | download.wireguard.com, official signed binary |
| Electron | 45.8.2 | npm |
| electron-builder | 26.18.0 | npm, build only |
| golang.zx2c4.com/wireguard/windows | 1.1.1 | profile parser used by the service |
| github.com/tailscale/wf | a7e78b7e3968 | Windows firewall rules for DNS leak protection |

Everything else is pinned in `package-lock.json` and `vpn/engine/go.sum`. The packaged app has no npm dependencies at run time.

Wintun is not included: WireGuard for Windows uses its own kernel driver, WireGuardNT, and has replaced Wintun with it.

## Signing

Set `CSC_LINK` and `CSC_KEY_PASSWORD` to a code-signing certificate before `npm run dist`; electron-builder then signs the app, the helpers and the installer. `wireguard.exe` is already signed by WireGuard LLC.

## Known limits

- 64-bit Intel and AMD PCs only. Windows on ARM is not built.
- No automatic updates. Run a newer `DUO-Setup.exe` over the old one; servers and settings are kept.
- One VPN connection at a time.
- With the kill switch on, local devices such as printers are blocked while connected, and switching servers lifts the block for a moment.
