import { h, s, icon, button, modal, confirm, attempt, toast, when, bytes, clock, latencyText, TYPE_LABEL } from './ui.js';

const page = (title, lead, ...content) => h('div', { class: 'page' }, h('header', {}, h('h2', {}, title), lead && h('p', { class: 'muted' }, lead)), ...content);

// --- Connections ------------------------------------------------------------

export function connections(ctx) {
  const panels = h('div', { class: 'panels' });
  const history = h('section', { class: 'history' });
  const el = page('Connections', 'DUO connects in two ways. Both use WireGuard, and you can mix them freely.', panels, history);

  const panel = (type, ic, text, needs, guide) => {
    const n = ctx.data.profiles.filter((p) => p.type === type).length;
    return h('section', { class: 'card panel' }, icon(ic, 26), h('h3', {}, TYPE_LABEL[type]), h('p', {}, text), h('p', { class: 'muted small' }, needs),
      h('div', { class: 'panel-foot' }, button('Add a server', () => ctx.wizard(type), { kind: 'primary', icon: 'plus' }), button('Guide', () => ctx.guide(guide), { kind: 'link', icon: 'book' }),
        h('span', { class: 'count' }, n === 1 ? '1 server' : `${n} servers`)));
  };
  const REASON = { user: 'Disconnected', lost: 'Connection lost', switched: 'Switched server' };
  let key = null;
  return {
    el,
    update() {
      const { profiles, history: items, settings } = ctx.data;
      const k = JSON.stringify([profiles.map((p) => p.type), items, settings.history]);
      if (k === key) return;
      key = k;
      panels.replaceChildren(
        panel('self-hosted', 'home', 'Your own server: a home PC, a Raspberry Pi, or any machine you control. You decide who can use it.', 'The server must be reachable from the internet. That usually means forwarding one UDP port on your router.', 'selfHosting'),
        panel('remote', 'link', 'A server run by someone else. Import the WireGuard file your provider or workplace gives you.', 'Speed, availability and privacy depend on that provider. DUO does not run, sell or recommend servers.', 'remote'));
      history.replaceChildren(
        h('div', { class: 'section-head' }, h('h3', {}, 'Recent connections'), items.length > 0 && button('Clear history', async () => { if (await attempt(window.duo.clearHistory())) toast('History cleared'); }, { kind: 'link' })),
        !settings.history ? h('p', { class: 'empty' }, 'Local history is off. You can turn it on in Settings, under Privacy.')
          : !items.length ? h('p', { class: 'empty' }, 'Finished connections appear here. They are stored only on this PC.')
            : h('div', { class: 'card table-card' }, h('table', {}, h('thead', {}, h('tr', {}, ...['Server', 'Started', 'Duration', 'Received', 'Sent', 'Ended'].map((t) => h('th', {}, t)))),
              h('tbody', {}, items.slice(0, 20).map((x) => h('tr', {}, h('td', {}, x.name), h('td', {}, when(x.start)), h('td', {}, clock(x.end - x.start)), h('td', {}, bytes(x.rx)), h('td', {}, bytes(x.tx)), h('td', {}, REASON[x.reason] ?? '')))))));
    },
  };
}

// --- Servers ----------------------------------------------------------------

export function servers(ctx) {
  const list = h('div', { class: 'server-list' });
  const el = page('Servers', null, list);
  const fastest = button('Find fastest', findFastest, { icon: 'bolt' });
  el.querySelector('header').append(h('div', { class: 'header-actions' }, fastest, button('Add a server', () => ctx.wizard(), { kind: 'primary', icon: 'plus' })));
  let key = null;
  let best = null;
  const testing = new Set();

  /** Tests every server that can carry all traffic and selects the quickest. */
  async function findFastest() {
    const queue = ctx.data.profiles.filter((p) => p.summary.fullTunnel);
    const answers = [];
    best = null;
    for (const p of queue) testing.add(p.id);
    render();
    const worker = async () => {
      for (let p = queue.shift(); p; p = queue.shift()) {
        const r = await window.duo.testProfile(p.id).catch(() => null);
        if (r?.ok && r.rttMs !== null) answers.push([r.rttMs, p]);
        testing.delete(p.id); render();
      }
    };
    await Promise.all([worker(), worker(), worker(), worker()]);
    if (!answers.length) { toast('None of your servers answered.', 'bad'); return; }
    const [ms, p] = answers.sort((a, b) => a[0] - b[0])[0];
    if (!(await attempt(window.duo.selectProfile(p.id)))) return;
    best = p.id; render();
    toast(`${p.name} answered first, in ${latencyText(ms)}. It is now selected.`);
  }

  async function test(p) {
    testing.add(p.id); render();
    const r = await attempt(window.duo.testProfile(p.id));
    testing.delete(p.id); render();
    if (r) toast(r.ok ? `${p.name} answered${r.rttMs ? ` in ${latencyText(r.rttMs)}` : ''}` : `${p.name}: ${r.detail}`, r.ok ? 'ok' : 'bad');
  }

  async function edit(p) {
    const name = h('input', { type: 'text', maxLength: 60, required: true, value: p.name, autofocus: true });
    const location = h('input', { type: 'text', maxLength: 60, value: p.location });
    await modal('Edit server', (close) => h('form', {
      onsubmit: async (e) => { e.preventDefault(); if (await attempt(window.duo.updateProfile(p.id, { name: name.value, location: location.value }))) close(true); },
    }, h('label', { class: 'field-row' }, h('span', {}, 'Name'), name),
    h('label', { class: 'field-row' }, h('span', {}, 'Location'), location, h('small', {}, 'A label for you. DUO does not verify it.')),
    h('div', { class: 'actions' }, button('Cancel', () => close()), h('button', { type: 'submit', class: 'btn primary' }, 'Save'))));
  }

  async function remove(p) {
    const active = ctx.data.vpn.profileId === p.id && !['disconnected', 'error'].includes(ctx.data.vpn.state);
    if (await confirm(`Remove ${p.name}?`, [
      active ? 'DUO will disconnect first. The saved profile and its private key are then deleted from this PC.' : 'The saved profile and its private key are deleted from this PC.',
      'To use this server again you will need its .conf file.'], 'Remove server', { danger: true })) {
      if (await attempt(window.duo.removeProfile(p.id))) toast(`${p.name} was removed`);
    }
  }

  function status(p) {
    const { vpn } = ctx.data;
    if (vpn.profileId === p.id && !['disconnected', 'error'].includes(vpn.state)) return vpn.state === 'connected' ? ['on', 'Connected'] : ['busy', { connecting: 'Connecting', disconnecting: 'Disconnecting' }[vpn.state]];
    if (testing.has(p.id)) return ['busy', 'Testing…'];
    if (p.test) return p.test.ok ? ['on', 'Reachable'] : ['bad', 'No answer'];
    return ['off', 'Not tested'];
  }

  function card(p) {
    const { vpn } = ctx.data;
    const active = vpn.profileId === p.id && !['disconnected', 'error'].includes(vpn.state);
    const [cls, text] = status(p);
    const ms = active ? vpn.latency : p.test?.ok ? p.test.rttMs : null;
    return h('article', { class: `card server${active ? ' active lit' : ''}` },
      h('div', { class: 'server-main' }, h('span', { class: 'server-icon' }, icon(p.type === 'remote' ? 'link' : 'home', 21)),
        h('div', { class: 'server-title' }, h('h3', {}, p.name, p.isDefault && h('span', { class: 'tag' }, 'Default'), best === p.id && h('span', { class: 'tag accent' }, 'Fastest')),
          h('p', { class: 'muted small' }, [TYPE_LABEL[p.type], p.provider, { free: 'Free (your note)', paid: 'Paid' }[p.access], p.location].filter(Boolean).join('  ·  '))),
        h('div', { class: 'server-state' }, h('span', { class: 'state' }, h('i', { class: `dot ${cls}` }), text), h('span', { class: 'muted small', title: p.test?.viaVpn ? 'Measured through the current VPN connection' : '' }, latencyText(ms))),
        active ? button('Disconnect', () => attempt(window.duo.disconnect()), { disabled: vpn.state === 'disconnecting' })
          : button('Connect', async () => { if (await attempt(window.duo.selectProfile(p.id))) { ctx.go('overview'); attempt(window.duo.connect()); } }, { kind: 'primary' })),
      h('details', { data: { id: p.id } }, h('summary', {}, 'Details'),
        h('dl', { class: 'facts' }, h('dt', {}, 'Server'), h('dd', {}, p.summary.endpoint), h('dt', {}, 'Traffic'), h('dd', {}, p.summary.fullTunnel ? 'All internet traffic' : p.summary.routes.join(', ')),
          h('dt', {}, 'DNS'), h('dd', {}, p.summary.dns.join(', ') || 'None'), h('dt', {}, 'Last connected'), h('dd', {}, when(p.lastConnectedAt))),
        ...p.summary.warnings.map((w) => h('p', { class: 'warning' }, icon('alert', 18), w)),
        h('div', { class: 'server-actions' }, button('Test', () => test(p), { kind: 'small', disabled: testing.has(p.id) }), button('Edit', () => edit(p), { kind: 'small' }),
          !p.isDefault && button('Make default', () => attempt(window.duo.setDefaultProfile(p.id)), { kind: 'small' }), button('Remove', () => remove(p), { kind: 'small danger-text' }))));
  }

  function render() {
    const { profiles, vpn } = ctx.data;
    const idle = ['disconnected', 'error'].includes(vpn.state);
    fastest.hidden = profiles.filter((p) => p.summary.fullTunnel).length < 2;
    fastest.disabled = !idle || testing.size > 0;
    fastest.title = idle ? 'Measures how quickly each server answers' : 'Disconnect first. Through the VPN the results would be wrong.';
    const k = JSON.stringify([profiles, [...testing], best, vpn.state, vpn.profileId, vpn.latency]);
    if (k === key) return;
    key = k;
    const open = new Set([...list.querySelectorAll('details[open]')].map((d) => d.dataset.id));
    const focus = document.activeElement?.closest?.('.server details')?.dataset.id;
    const focusText = document.activeElement?.textContent;
    list.replaceChildren(...(profiles.length ? profiles.map(card) : [h('div', { class: 'empty-state' }, icon('servers', 34), h('h3', {}, 'No servers yet'),
      h('p', { class: 'muted' }, 'Import a WireGuard profile from your own server or a provider to get started.'), button('Add a server', () => ctx.wizard(), { kind: 'primary', icon: 'plus' }))]));
    for (const d of list.querySelectorAll('details')) {
      if (open.has(d.dataset.id)) d.open = true;
      if (d.dataset.id === focus) [...d.querySelectorAll('summary,button')].find((b) => b.textContent === focusText)?.focus();
    }
  }
  return { el, update: render };
}

// --- Settings ---------------------------------------------------------------

export function settings(ctx) {
  const set = async (patch) => { const ok = await attempt(window.duo.setSettings(patch)); if (!ok) sync(); return ok; };
  const controls = [];
  const bind = (key, input, read, write) => { controls.push(() => read(ctx.data.settings[key])); input.addEventListener('change', write); return input; };
  const toggle = (key, before) => {
    const i = h('input', { type: 'checkbox', role: 'switch', class: 'switch' });
    return bind(key, i, (v) => { i.checked = v; }, async () => {
      if (before && !(await before(i.checked))) { sync(); return; }
      set({ [key]: i.checked });
    });
  };
  const select = (key, options, num) => {
    const i = h('select', {}, ...options.map(([v, t]) => h('option', { value: String(v) }, t)));
    return bind(key, i, (v) => { i.value = String(v); }, () => set({ [key]: num ? Number(i.value) : i.value }));
  };
  const row = (title, text, control) => h('label', { class: 'setting' }, h('span', { class: 'setting-text' }, h('strong', {}, title), text && h('span', { class: 'muted small' }, text)), control);
  const group = (title, ...rows) => h('section', { class: 'group' }, h('h3', {}, title), h('div', { class: 'card' }, ...rows));

  const dnsInput = h('input', { type: 'text', placeholder: '9.9.9.9, 149.112.112.112', spellcheck: false, 'aria-label': 'Custom DNS servers' });
  const dnsError = h('small', { class: 'inline-error', hidden: true }, 'Enter up to four IP addresses, separated by commas.');
  const dnsMode = h('select', {}, h('option', { value: 'profile' }, 'From the profile'), h('option', { value: 'custom' }, 'Custom servers'));
  const custom = h('div', { class: 'setting sub' }, h('span', { class: 'setting-text' }, h('strong', {}, 'Custom servers'), h('span', { class: 'muted small' }, 'Reached through the VPN, so the operator sees your server’s address, not yours.'), dnsError), dnsInput);
  controls.push(() => {
    const st = ctx.data.settings;
    if (document.activeElement !== dnsMode) dnsMode.value = st.dnsMode;
    if (document.activeElement !== dnsInput) dnsInput.value = st.customDns.join(', ');
    custom.hidden = dnsMode.value !== 'custom';
  });
  const isIp = (v) => /^(\d{1,3}\.){3}\d{1,3}$/.test(v) || (v.includes(':') && /^[0-9a-f:.]+$/i.test(v));
  const saveDns = async () => {
    custom.hidden = dnsMode.value !== 'custom';
    const servers = dnsInput.value.split(/[\s,]+/).filter(Boolean);
    const valid = servers.length > 0 && servers.length <= 4 && servers.every(isIp);
    dnsError.hidden = dnsMode.value !== 'custom' || valid || !servers.length;
    if (dnsMode.value === 'profile') set({ dnsMode: 'profile' });
    else if (valid) { try { const r = await window.duo.setSettings({ dnsMode: 'custom', customDns: servers }); dnsError.hidden = !r?.error; } catch { dnsError.hidden = false; } }
  };
  dnsMode.addEventListener('change', saveDns); dnsInput.addEventListener('change', saveDns);

  const askKillSwitch = (on) => !on || confirm('Turn on the kill switch?', [
    'While you are connected, Windows will block all traffic that does not go through the VPN. If the server stops answering, you have no internet until it returns or you press Disconnect.',
    'Printers, network drives and other devices on your local network are blocked too.',
    'Disconnecting, quitting or uninstalling DUO, or restarting the PC, always removes the block. It applies only to profiles that send all traffic through the VPN.'], 'Turn on');

  const el = page('Settings', null,
    group('General',
      row('Launch on Windows startup', 'DUO opens when you sign in. It does not connect by itself.', toggle('launchAtStartup')),
      row('Minimize to system tray', 'Minimizing or closing the window keeps DUO running next to the clock.', toggle('minimizeToTray')),
      row('Start minimized', 'Open in the system tray instead of showing the window.', toggle('startMinimized')),
      row('Reconnect automatically', 'If the server stops answering, DUO keeps trying.', toggle('autoReconnect'))),
    group('Network',
      row('Kill switch', 'Blocks all other traffic while connected, even if the VPN drops.', toggle('killSwitch', askKillSwitch)),
      row('DNS servers', 'Who answers website lookups while connected. DUO blocks all others when all traffic uses the VPN.', dnsMode), custom,
      row('IPv6', 'Many VPN servers carry IPv4 only. “Prevent leaks” holds back IPv6 in that case.', select('ipv6Mode', [['protect', 'Prevent leaks'], ['profile', 'Follow the profile']])),
      row('Connection timeout', 'How long to wait for the server before giving up.', select('connectionTimeout', [[5, '5 seconds'], [10, '10 seconds'], [15, '15 seconds'], [30, '30 seconds'], [60, '60 seconds']], true))),
    group('Appearance',
      row('Theme', 'DUO has one theme.', h('span', { class: 'muted' }, 'Dark emerald')),
      row('Animations', 'Also off when Windows animation effects are off.', toggle('animations'))),
    group('Privacy',
      row('Local connection history', 'Server names, times and amounts of data, stored encrypted on this PC. Turning this off deletes it. DUO never records what you visit.', toggle('history')),
      h('div', { class: 'setting' }, h('span', { class: 'setting-text' }, h('strong', {}, 'Clear local history'), h('span', { class: 'muted small' }, 'Also resets “last connected” for every server.')), button('Clear', async () => { if (await attempt(window.duo.clearHistory())) toast('History cleared'); }, { kind: 'small' })),
      row('Show public IP address', 'Asks Cloudflare (1.1.1.1) for the address websites see: at start, and after you connect or disconnect. Also used to find the best packet size when your server ignores pings.', toggle('publicIpLookup')),
      h('p', { class: 'muted small foot' }, 'DUO has no analytics, no account and no telemetry.')));
  function sync() { for (const c of controls) c(); }
  return { el, update: sync };
}

// --- Diagnostics ------------------------------------------------------------

export function diagnostics(ctx) {
  const checks = h('div', { class: 'card checks' }, h('p', { class: 'muted' }, 'Collecting…'));
  const leaks = h('div', { class: 'card checks' }, h('p', { class: 'muted' }, 'Checks where your IPv4, IPv6 and DNS traffic really goes right now.'));
  const log = h('pre', { class: 'log', tabIndex: 0, 'aria-label': 'Technical log' });
  const STATUS = { pass: ['check', 'ok'], warn: ['alert', 'warn'], fail: ['stop', 'bad'], info: ['info', 'muted'] };
  const line = (st, title, text) => h('div', { class: 'check' }, h('span', { class: STATUS[st][1] }, icon(STATUS[st][0], 19)), h('div', {}, h('strong', {}, title), h('p', { class: 'muted small' }, text)));
  const run = button('Run leak check', async () => {
    run.disabled = true;
    leaks.replaceChildren(h('p', { class: 'muted' }, 'Checking…'));
    const r = await attempt(window.duo.leakCheck());
    leaks.replaceChildren(...(Array.isArray(r) ? r.map((x) => line(x.status, x.title, x.detail)) : [h('p', { class: 'muted' }, 'The check could not run.')]));
    run.disabled = false;
  });
  async function load() {
    const d = await attempt(window.duo.diagnostics());
    if (!d?.checks) return;
    const t = d.tunnel;
    checks.replaceChildren(...d.checks.map((c) => line(c.ok === null ? 'info' : c.ok ? 'pass' : 'fail', c.label, c.value)),
      line('info', 'Tunnel', t.active ? `Active. Last handshake ${t.lastHandshake ? `${Math.round((Date.now() - t.lastHandshake) / 1000)} s ago` : 'none yet'}. Internet route: IPv4 ${t.routing?.v4 ?? 'unknown'}, IPv6 ${t.routing?.v6 ?? 'unknown'}.` : 'Not active'),
      line('info', 'Network adapters', d.adapters.map((a) => a.name).join(', ') || 'Unknown'));
    const end = log.scrollTop + log.clientHeight >= log.scrollHeight - 4;
    log.textContent = d.log.join('\n') || 'Nothing logged yet.';
    if (end) log.scrollTop = log.scrollHeight;
  }
  const el = page('Diagnostics', 'Technical details for solving problems. Keys never appear here.',
    h('section', { class: 'group' }, h('div', { class: 'section-head' }, h('h3', {}, 'System'), button('Refresh', load, { kind: 'link' })), checks),
    h('section', { class: 'group' }, h('div', { class: 'section-head' }, h('h3', {}, 'Leak check'), run), leaks),
    h('section', { class: 'group' }, h('div', { class: 'section-head' }, h('h3', {}, 'Log'), h('span', {},
      button('Copy report', async () => { if (await attempt(window.duo.copyDiagnostics())) toast('Report copied, with addresses and names removed'); }, { kind: 'link' }),
      button('Save report', async () => { if ((await attempt(window.duo.saveDiagnostics())) === true) toast('Report saved'); }, { kind: 'link' }))), log));
  load();
  return { el, update() {} };
}

// --- About ------------------------------------------------------------------

export function about(ctx) {
  const a = ctx.data.app;
  const el = page('About DUO', null,
    h('section', { class: 'card about' }, h('h3', {}, `DUO ${a.version}`), h('p', {}, 'A personal VPN app for your own servers and the ones you are given access to. Free to install and use.'),
      h('dl', { class: 'facts' }, h('dt', {}, 'WireGuard for Windows'), h('dd', {}, a.engine), h('dt', {}, 'Electron'), h('dd', {}, a.electron), h('dt', {}, 'Chromium'), h('dd', {}, a.chromium), h('dt', {}, 'Node.js'), h('dd', {}, a.node))),
    h('section', { class: 'group' }, h('h3', {}, 'What a VPN does, and what it does not'), h('div', { class: 'card prose' },
      h('p', {}, 'DUO encrypts traffic between this PC and your VPN server. Networks in between, such as public Wi-Fi or your internet provider, cannot read or change it.'),
      h('p', {}, 'It does not make you anonymous. The server’s operator can see which services you connect to, and websites can still recognise you by your account, cookies or browser.'))),
    h('section', { class: 'group' }, h('h3', {}, 'Help'), h('div', { class: 'button-row' }, button('Set up your own server', () => ctx.guide('selfHosting'), { icon: 'book' }), button('Using a remote server', () => ctx.guide('remote'), { icon: 'book' }), button('Diagnostics', () => ctx.go('diagnostics'), { icon: 'pulse' }))),
    h('p', { class: 'muted small foot' }, 'WireGuard is a registered trademark of Jason A. Donenfeld. DUO is an independent project and is not endorsed by him. Licences of all bundled software are in the “licenses” folder of the installation.'),
    button('wireguard.com', () => attempt(window.duo.openLink('wireguard')), { kind: 'link' }));
  return { el, update() {} };
}

export { s };
