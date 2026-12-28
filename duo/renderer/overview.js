import { h, s, icon, button, rate, clock, latencyText, TYPE_LABEL, attempt } from './ui.js';

const circle = (r, cls, extra = {}) => s('circle', { cx: 175, cy: 175, r, class: cls, pathLength: 360, ...extra });
// Speed gauges run on a logarithmic scale from 10 kbps to 1 Gbps.
const gauge = (b) => (b ? Math.min(1, Math.max(0, Math.log10((b * 8) / 1e4) / 5)) : 0);
const SPAN = 118;

const PHASE = {
  service: 'Starting the VPN service',
  tunnel: 'Opening the tunnel',
  handshake: 'Waiting for the server',
  reconnecting: 'Trying again',
  waiting: 'Not protected',
  blocked: 'Kill switch is blocking traffic',
};

/** Builds the dashboard once; update() then only touches what changed. */
export function overview(ctx) {
  // --- Dial ---
  const marker = s('g', { class: 'marker' }, s('circle', { cx: 175, cy: 15, r: 3.5 }));
  const down = circle(144, 'band value', { transform: 'rotate(-78 175 175)', 'stroke-dasharray': '0 360' });
  const up = circle(144, 'band value', { transform: 'translate(350 0) scale(-1 1) rotate(-78 175 175)', 'stroke-dasharray': '0 360' });
  const dial = s('svg', { viewBox: '0 0 350 350', class: 'dial', 'aria-hidden': 'true' },
    circle(160, 'hair'),
    circle(144, 'band track', { transform: 'rotate(-78 175 175)', 'stroke-dasharray': `${SPAN} 360` }),
    circle(144, 'band track', { transform: 'translate(350 0) scale(-1 1) rotate(-78 175 175)', 'stroke-dasharray': `${SPAN} 360` }),
    down, up,
    s('path', { class: 'glyph', d: 'M187 25v12M183 33l4 4 4-4' }),
    s('path', { class: 'glyph', d: 'M163 37V25M159 29l4-4 4 4' }),
    circle(128, 'ticks', { 'stroke-dashoffset': -2.65 }), // no dash may cross a quarter point
    circle(114, 'state-ring'),
    circle(114, 'sweep', { 'stroke-dasharray': '70 290' }),
    marker);
  const label = h('span', { class: 'dial-label' });
  const sub = h('span', { class: 'dial-sub' });
  const hint = h('span', { class: 'dial-hint' });
  const core = h('button', { type: 'button', class: 'core', onclick: () => ctx.toggle() }, icon('bolt', 38), label, h('span', { class: 'dial-lines' }, sub, hint));
  const notice = h('div', { class: 'notice', role: 'alert', hidden: true });
  const dialBox = h('section', { class: 'dial-box' }, h('div', { class: 'dial-wrap' }, dial, core), notice);

  // --- Connection info ---
  const rows = {};
  const row = (key, ic, name) => {
    rows[key] = h('dd', {});
    return h('div', { class: 'row' }, h('dt', {}, icon(ic, 19), name), rows[key]);
  };
  const info = h('section', { class: 'info card' },
    h('h2', { class: 'eyebrow' }, 'Connection info'),
    h('dl', {},
      row('status', 'shield', 'Status'), row('server', 'servers', 'Server'), row('routing', 'route', 'Routing'),
      row('ip', 'link', 'Public IP'), row('duration', 'clock', 'Duration'),
      h('hr'),
      row('ping', 'bolt', 'Ping'), row('down', 'down', 'Download'), row('up', 'up', 'Upload')));

  // --- Bottom bar ---
  const mode = h('select', { 'aria-label': 'Connection mode', onchange: () => ctx.setMode(mode.value) },
    ...Object.entries(TYPE_LABEL).map(([v, t]) => h('option', { value: v }, t)));
  const server = h('select', { 'aria-label': 'Selected server', onchange: () => ctx.select(server.value) });
  // Shows a long name with an ellipsis instead of pushing the arrow away.
  const chosen = h('button', { type: 'button' }, document.createElement('selectedcontent'));
  const add = button('Add a server', () => ctx.wizard(ctx.mode()), { icon: 'plus', kind: 'link' });
  const chart = trafficChart();
  const dot = h('i', { class: 'dot' });
  const bar = h('section', { class: 'bar card' },
    h('div', { class: 'cell' }, h('span', { class: 'mode-icon' }, icon('home', 26), icon('link', 26)), h('div', { class: 'field' }, h('span', { class: 'eyebrow' }, 'Connection mode'), mode)),
    h('div', { class: 'cell' }, dot, h('div', { class: 'field' }, h('span', { class: 'eyebrow' }, 'Selected server'), server, add)),
    chart.el);

  const el = h('div', { class: 'overview' }, dialBox, info, bar);
  let optionsKey = '';
  let noticeKey = '';
  const put = (node, text) => { if (node.textContent !== text) node.textContent = text; };

  function setNotice(n) {
    const key = JSON.stringify([n?.title, n?.detail, n?.action]);
    if (key === noticeKey) return;
    noticeKey = key;
    notice.hidden = !n;
    if (!n) { notice.replaceChildren(); return; }
    notice.className = `notice ${n.kind}`;
    notice.replaceChildren(icon(n.kind === 'bad' ? 'alert' : 'info', 20),
      h('div', {}, h('strong', {}, n.title), h('p', {}, n.detail)),
      ...(n.action ? [button(n.action, n.run, { kind: 'small' })] : []));
  }

  function update() {
    const { vpn, profiles } = ctx.data;
    const st = vpn.state;
    const current = profiles.find((p) => p.id === (st === 'disconnected' ? ctx.selected()?.id : vpn.profileId));
    const full = vpn.protection?.fullTunnel;
    el.dataset.state = vpn.phase === 'blocked' ? 'blocked' : vpn.phase === 'waiting' ? 'waiting' : st;

    put(label, { disconnected: 'Connect', connecting: vpn.attempt || vpn.phase === 'blocked' ? 'Reconnecting…' : 'Connecting…', connected: full ? 'Protected' : 'Connected', disconnecting: 'Disconnecting…', error: vpn.phase === 'blocked' ? 'Blocked' : 'Connect' }[st]);
    put(sub, {
      disconnected: current ? 'Secure your connection' : 'Add a server to begin',
      connecting: PHASE[vpn.phase] ?? '',
      connected: full ? current?.name ?? '' : 'Selected networks only',
      disconnecting: 'Restoring your network',
      error: vpn.phase === 'blocked' ? 'Kill switch is on' : 'Try again',
    }[st]);
    put(hint, st === 'connecting' ? 'Cancel' : st === 'connected' || vpn.phase === 'blocked' ? 'Disconnect' : sub.textContent);
    core.disabled = st === 'disconnecting';
    core.setAttribute('aria-label', `${label.textContent}. ${sub.textContent}`);

    put(rows.status, { disconnected: 'Disconnected', connecting: vpn.attempt || vpn.phase === 'blocked' ? 'Reconnecting' : 'Connecting', connected: 'Connected', disconnecting: 'Disconnecting', error: 'Error' }[st]);
    put(rows.server, current?.name ?? 'None selected');
    put(rows.routing, st === 'connected' && vpn.routing
      ? full ? (vpn.routing.v4 === 'tunnel' ? 'All traffic' : 'Not through VPN') : 'Selected networks'
      : vpn.phase === 'blocked' ? 'Blocked' : 'Direct');
    rows.routing.classList.toggle('bad', Boolean(st === 'connected' && full && vpn.routing && vpn.routing.v4 !== 'tunnel'));
    const ip = vpn.publicIp;
    put(rows.ip, ['connecting', 'disconnecting'].includes(st) && ip.state !== 'off' ? '--' : { off: 'Lookup is off', loading: 'Checking…', unavailable: 'Unavailable', ok: ip.v4 ?? ip.v6 }[ip.state]);
    rows.ip.title = ip.state === 'ok' ? [ip.v4, ip.v6, ip.country && `Location by IP: ${new Intl.DisplayNames('en', { type: 'region' }).of(ip.country)}`].filter(Boolean).join('\n') : '';
    const live = st === 'connected' ? vpn.stats : null;
    put(rows.ping, latencyText(vpn.latency));
    put(rows.down, rate(live?.rxRate));
    put(rows.up, rate(live?.txRate));
    down.setAttribute('stroke-dasharray', `${gauge(live?.rxRate) * SPAN} 360`);
    up.setAttribute('stroke-dasharray', `${gauge(live?.txRate) * SPAN} 360`);
    chart.update(ctx.samples, Boolean(live));
    tick();

    const m = ctx.mode();
    const list = profiles.filter((p) => p.type === m);
    if (mode.value !== m) mode.value = m;
    bar.dataset.mode = m;
    const key = JSON.stringify(list.map((p) => [p.id, p.name]));
    if (key !== optionsKey) {
      optionsKey = key;
      server.replaceChildren(chosen, ...list.map((p) => h('option', { value: p.id }, p.name)));
    }
    server.hidden = !list.length;
    add.hidden = Boolean(list.length);
    const sel = ctx.selected();
    if (sel && server.value !== sel.id) server.value = sel.id;
    const busy = ['connecting', 'disconnecting'].includes(st);
    const mine = sel && sel.id === vpn.profileId;
    dot.className = `dot ${mine && st === 'connected' ? 'on' : mine && busy ? 'busy' : ''}`;
    mode.disabled = busy; server.disabled = busy;

    setNotice(pickNotice(ctx, sel, st, vpn));
  }

  function tick() {
    const { vpn } = ctx.data;
    const on = vpn.since && ['connected', 'connecting'].includes(vpn.state);
    const ms = on ? Date.now() - vpn.since : 0;
    put(rows.duration, on ? clock(ms) : '00:00:00');
    marker.setAttribute('transform', `rotate(${on ? Math.floor(ms / 1000) % 60 * 6 : 0} 175 175)`);
    if (vpn.phase === 'waiting' && vpn.retryAt) put(sub, `Not protected. Next try in ${Math.max(0, Math.ceil((vpn.retryAt - Date.now()) / 1000))} s`);
  }

  return { el, update, tick };
}

function pickNotice(ctx, sel, st, vpn) {
  if (st === 'error') {
    return vpn.phase === 'blocked'
      ? { kind: 'bad', ...vpn.error, action: 'Disconnect', run: () => attempt(window.duo.disconnect()) }
      : { kind: 'bad', ...vpn.error, action: 'Diagnostics', run: () => ctx.go('diagnostics') };
  }
  if (vpn.phase === 'blocked') return { kind: 'bad', title: 'The server stopped answering', detail: 'All other traffic is blocked until it is back. Disconnect to use the internet without the VPN.', action: 'Disconnect', run: () => attempt(window.duo.disconnect()) };
  if (st !== 'connected') return null;
  if (sel && sel.id !== vpn.profileId) return { kind: 'info', title: `Switch to ${sel.name}?`, detail: 'You are still connected to the previous server.', action: 'Switch', run: () => attempt(window.duo.connect()) };
  if (ctx.needsReconnect) return { kind: 'info', title: 'Network settings changed', detail: 'They apply the next time you connect.', action: 'Reconnect', run: () => attempt(window.duo.connect()) };
  if (vpn.protection?.fullTunnel && !vpn.protection.dns.length) return { kind: 'info', title: 'Website lookups may bypass the VPN', detail: 'This profile has no DNS server. Add one in Settings, under Network.', action: 'Settings', run: () => ctx.go('settings') };
  return null;
}

const N = 60;
/** One series: total traffic through the tunnel over the last minute. */
function trafficChart() {
  const area = s('path', { class: 'area' });
  const line = s('path', { class: 'series' });
  const cursor = s('path', { class: 'cursor' });
  const svg = s('svg', { viewBox: '0 0 200 44', preserveAspectRatio: 'none', role: 'img', 'aria-label': 'Traffic through the VPN over the last 60 seconds' },
    s('path', { class: 'base', d: 'M0 43.500H200' }), area, line, cursor);
  const value = h('span', { class: 'chart-value' });
  const el = h('div', { class: 'cell chart' }, h('div', { class: 'chart-head' }, h('span', { class: 'eyebrow' }, 'Traffic, 60 s'), value), svg);
  let data = [];
  let live = false;
  let hover = null;
  const draw = () => {
    const max = Math.max(12500, ...data); // never blow up noise below 100 kbps
    const x = (i) => (200 * (i + N - data.length)) / (N - 1);
    const y = (v) => 43 - 40 * (v / max);
    const pts = data.map((v, i) => `${x(i).toFixed(1)} ${y(v).toFixed(1)}`);
    line.setAttribute('d', pts.length > 1 ? `M${pts.join('L')}` : '');
    area.setAttribute('d', pts.length > 1 ? `M${x(0).toFixed(1)} 43.500L${pts.join('L')}L200 43.500Z` : '');
    const i = hover === null ? null : Math.round(hover * (N - 1)) - (N - data.length);
    const ok = i !== null && i >= 0 && i < data.length;
    cursor.setAttribute('d', ok ? `M${x(i).toFixed(1)} 0V43.500` : '');
    const text = ok ? `${rate(data[i])}, ${data.length - 1 - i} s ago` : live && data.length > 1 ? `Peak ${rate(Math.max(...data))}` : '--';
    if (value.textContent !== text) value.textContent = text;
  };
  svg.addEventListener('pointermove', (e) => { const r = svg.getBoundingClientRect(); hover = (e.clientX - r.left) / r.width; draw(); });
  svg.addEventListener('pointerleave', () => { hover = null; draw(); });
  return { el, update(samples, on) { data = on ? samples : []; live = on; draw(); } };
}
