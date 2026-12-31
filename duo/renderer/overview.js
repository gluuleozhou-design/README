import { h, s, icon, setIcon, button, rate, clock, latencyText, TYPE_LABEL, attempt } from './ui.js';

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
  const marker = s('g', { class: 'marker' }, s('circle', { cx: 175, cy: 15, r: 8, class: 'halo' }), s('circle', { cx: 175, cy: 15, r: 3.5 }));
  const down = circle(144, 'band value', { stroke: 'url(#g-band)', transform: 'rotate(-78 175 175)', 'stroke-dasharray': '0 360' });
  const up = circle(144, 'band value', { stroke: 'url(#g-band)', transform: 'translate(350 0) scale(-1 1) rotate(-78 175 175)', 'stroke-dasharray': '0 360' });
  const stops = (...list) => list.map(([offset, cls]) => s('stop', { offset, class: cls }));
  const dial = s('svg', { viewBox: '0 0 350 350', class: 'dial', 'aria-hidden': 'true' },
    s('defs', {},
      // Runs along the gauge arcs, from their start to their end.
      s('linearGradient', { id: 'g-band', gradientUnits: 'userSpaceOnUse', x1: 319, y1: 175, x2: 107, y2: 302 }, ...stops([0, 'c-deep'], [0.55, 'c-accent'], [1, 'c-lit'])),
      s('linearGradient', { id: 'g-ring', x1: 0, y1: 1, x2: 1, y2: 0 }, ...stops([0, 'c-lit'], [0.45, 'c-accent'], [1, 'c-ring-end'])),
      s('linearGradient', { id: 'g-hair', x1: 1, y1: 0, x2: 0, y2: 1 }, ...stops([0, 'c-accent'], [0.4, 'c-border'], [1, 'c-border']))),
    circle(160, 'hair', { stroke: 'url(#g-hair)' }),
    circle(144, 'band track', { transform: 'rotate(-78 175 175)', 'stroke-dasharray': `${SPAN} 360` }),
    circle(144, 'band track', { transform: 'translate(350 0) scale(-1 1) rotate(-78 175 175)', 'stroke-dasharray': `${SPAN} 360` }),
    down, up,
    s('path', { class: 'glyph', d: 'M187 25v12M183 33l4 4 4-4' }),
    s('path', { class: 'glyph', d: 'M163 37V25M159 29l4-4 4 4' }),
    circle(128, 'ticks', { 'stroke-dashoffset': -1.25 }), // no dash may cross a quarter point
    circle(114, 'state-ring', { stroke: 'url(#g-ring)' }),
    marker);
  const label = h('span', { class: 'dial-label' });
  const sub = h('span', { class: 'dial-sub' });
  const hint = h('span', { class: 'dial-hint' });
  const coreIcon = icon('bolt', 38);
  const core = h('button', { type: 'button', class: 'core', onclick: () => ctx.toggle() }, coreIcon, label, h('span', { class: 'dial-lines' }, sub, hint));
  const notice = h('div', { class: 'notice', role: 'alert', hidden: true });
  const dialBox = h('section', { class: 'dial-box' }, h('div', { class: 'dial-space' }, h('div', { class: 'dial-wrap' }, h('i', { class: 'aura' }), h('i', { class: 'ripple' }), dial, h('i', { class: 'comet' }), core)), notice);

  // --- Connection info ---
  const rows = {};
  const row = (key, ic, name, cls = '') => {
    rows[key] = h('dd', {});
    return h('div', { class: `row ${cls}` }, h('dt', {}, icon(ic, 19), name), rows[key]);
  };
  const info = h('section', { class: 'info card lit' },
    h('h2', { class: 'eyebrow' }, 'Connection info'),
    h('dl', {},
      row('status', 'shield', 'Status'), row('server', 'servers', 'Server'), row('routing', 'route', 'Routing'),
      row('ip', 'link', 'Public IP'), row('duration', 'clock', 'Duration'),
      h('hr'),
      row('ping', 'bolt', 'Ping'),
      h('div', { class: 'tiles' }, row('down', 'down', 'Download', 'tile'), row('up', 'up', 'Upload', 'tile'))));

  // --- Bottom bar ---
  const mode = h('select', { 'aria-label': 'Connection mode', onchange: () => ctx.setMode(mode.value) },
    ...Object.entries(TYPE_LABEL).map(([v, t]) => h('option', { value: v }, t)));
  const server = h('select', { 'aria-label': 'Selected server', onchange: () => ctx.select(server.value) });
  // Shows a long name with an ellipsis instead of pushing the arrow away.
  const chosen = h('button', { type: 'button' }, document.createElement('selectedcontent'));
  const add = button('Add a server', () => ctx.wizard(ctx.mode()), { icon: 'plus', kind: 'link' });
  const chart = trafficChart();
  const dot = h('i', { class: 'dot' });
  const bar = h('section', { class: 'bar card lit' },
    h('div', { class: 'cell' }, h('span', { class: 'mode-icon' }, icon('home', 26), icon('link', 26)), h('div', { class: 'field' }, h('span', { class: 'eyebrow' }, 'Connection mode'), mode)),
    h('div', { class: 'cell' }, dot, h('div', { class: 'field' }, h('span', { class: 'eyebrow' }, 'Selected server'), server, add)),
    chart.el);

  const el = h('div', { class: 'overview' }, dialBox, info, bar);
  let optionsKey = '';
  let noticeKey = '';
  const put = (node, text) => { if (node.textContent !== text) node.textContent = text; };

  /** The number large, its unit small. */
  const putRate = (node, text) => {
    if (node.textContent === text) return;
    const [n, unit] = text.split(' ');
    node.replaceChildren(h('b', {}, n), ` ${unit}`);
  };
  const turn = (node, value) => {
    node.setAttribute('stroke-dasharray', `${value * SPAN} 360`);
    node.classList.toggle('zero', !value);
  };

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
    const was = el.dataset.state;
    el.dataset.state = vpn.phase === 'blocked' ? 'blocked' : vpn.phase === 'waiting' ? 'waiting' : st;

    // Only for a connection made while watching, not when returning to this page.
    if (was && was !== 'connected' && st === 'connected') el.classList.add('arrived');
    else if (st !== 'connected') el.classList.remove('arrived');
    setIcon(coreIcon, st === 'connected' && full ? 'shield' : 'bolt');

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
    rows.status.classList.toggle('good', st === 'connected');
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
    putRate(rows.down, rate(live?.rxRate));
    putRate(rows.up, rate(live?.txRate));
    turn(down, gauge(live?.rxRate));
    turn(up, gauge(live?.txRate));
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

/** A smooth line through all points that never goes above or below them, so it shows no values that were not measured. */
function smooth(p) {
  const f = (v) => v.toFixed(1);
  const slope = p.slice(1).map((b, i) => (b[1] - p[i][1]) / (b[0] - p[i][0]));
  const m = p.map((_, i) => {
    if (i === 0) return slope[0];
    if (i === p.length - 1) return slope.at(-1);
    const [a, b] = [slope[i - 1], slope[i]];
    return a * b <= 0 ? 0 : (2 * a * b) / (a + b);
  });
  return p.slice(1).reduce((d, b, i) => {
    const a = p[i]; const dx = (b[0] - a[0]) / 3;
    return `${d}C${f(a[0] + dx)} ${f(a[1] + m[i] * dx)} ${f(b[0] - dx)} ${f(b[1] - m[i + 1] * dx)} ${f(b[0])} ${f(b[1])}`;
  }, `M${f(p[0][0])} ${f(p[0][1])}`);
}

const N = 60;
/** One series: total traffic through the tunnel over the last minute. */
function trafficChart() {
  const area = s('path', { class: 'area' });
  const line = s('path', { class: 'series' });
  const now = s('path', { class: 'now' });
  const cursor = s('path', { class: 'cursor' });
  const svg = s('svg', { viewBox: '0 0 200 44', preserveAspectRatio: 'none', role: 'img', 'aria-label': 'Traffic through the VPN over the last 60 seconds' },
    s('defs', {}, s('linearGradient', { id: 'g-area', x1: 0, y1: 0, x2: 0, y2: 1 }, s('stop', { offset: 0, class: 'c-area' }), s('stop', { offset: 1, class: 'c-area clear' }))),
    s('path', { class: 'base', d: 'M0 43.500H200' }), area, line, now, cursor);
  const value = h('span', { class: 'chart-value' });
  const el = h('div', { class: 'cell chart' }, h('div', { class: 'chart-head' }, h('span', { class: 'eyebrow' }, 'Traffic, 60 s'), value), svg);
  let data = [];
  let live = false;
  let hover = null;
  const draw = () => {
    const max = Math.max(12500, ...data); // never blow up noise below 100 kbps
    const x = (i) => (200 * (i + N - data.length)) / (N - 1);
    const y = (v) => 43 - 40 * (v / max);
    const pts = data.map((v, i) => [x(i), y(v)]);
    const d = pts.length > 1 ? smooth(pts) : '';
    line.setAttribute('d', d);
    area.setAttribute('d', d && `${d}L200 43.500L${pts[0][0].toFixed(1)} 43.500Z`);
    now.setAttribute('d', d && `M200 ${pts.at(-1)[1].toFixed(1)}h0`);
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
