// Tiny DOM toolkit. All text goes in as text nodes, never as HTML.
const SVG = 'http://www.w3.org/2000/svg';

export function h(tag, props = {}, ...children) {
  const el = document.createElement(tag);
  apply(el, props);
  el.append(...children.flat(3).filter((c) => c !== null && c !== undefined && c !== false));
  return el;
}

export function s(tag, props = {}, ...children) {
  const el = document.createElementNS(SVG, tag);
  for (const [k, v] of Object.entries(props)) if (v !== undefined) el.setAttribute(k, v);
  el.append(...children);
  return el;
}

function apply(el, props) {
  for (const [k, v] of Object.entries(props)) {
    if (v === undefined || v === null) continue;
    if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'class') el.className = v;
    else if (k === 'data') Object.assign(el.dataset, v);
    else if (k in el && k !== 'list' && !k.startsWith('aria')) el[k] = v;
    else el.setAttribute(k, v);
  }
}

const ICONS = {
  home: 'M4 11 12 4l8 7M6 9.500V20h12V9.500M10 20v-6h4v6',
  link: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM3.500 12h17M12 3c-5 5.500-5 12.500 0 18M12 3c5 5.500 5 12.500 0 18',
  servers: 'M4 4h16v6H4zM4 14h16v6H4zM7.500 7h.01M7.500 17h.01M11 7h6M11 17h6',
  gear: 'M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6ZM10.300 3h3.400l.5 2.500 1.700 1 2.400-.9 1.700 3-1.900 1.600v2l1.900 1.600-1.700 3-2.400-.9-1.700 1-.5 2.600h-3.400l-.5-2.600-1.700-1-2.400.9-1.700-3 1.900-1.600v-2L4 8.600l1.700-3 2.400.9 1.700-1z',
  info: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM12 11v5M12 8h.01',
  bolt: 'M13 3 5 13.500h6L10.500 21 19 10.500h-6.200z',
  shield: 'M12 3 5 5.500V11c0 4.600 2.900 8 7 10 4.100-2 7-5.400 7-10V5.500zM9 11.800l2.200 2.200L15 10',
  shieldPlain: 'M12 3 5 5.500V11c0 4.600 2.900 8 7 10 4.100-2 7-5.400 7-10V5.500z',
  route: 'M6 16.500a2 2 0 1 0 0 4 2 2 0 0 0 0-4ZM18 3.500a2 2 0 1 0 0 4 2 2 0 0 0 0-4ZM8 18.500h6.500a3.250 3.250 0 0 0 0-6.500h-5a3.250 3.250 0 0 1 0-6.500H16',
  clock: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM12 7.500V12l3 2',
  down: 'M12 4v16M6 14l6 6 6-6',
  up: 'M12 20V4M6 10l6-6 6 6',
  plus: 'M12 5v14M5 12h14',
  file: 'M7 3h7l4 4v14H7zM14 3v4h4',
  paste: 'M8 5H6v16h12V5h-2M9 3h6v4H9z',
  check: 'm5 12.500 4.500 4.500L19 7.500',
  alert: 'M12 4 3 20h18zM12 10v4.500M12 17h.01',
  stop: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM9 9l6 6M15 9l-6 6',
  book: 'M5 4h5.500A1.500 1.500 0 0 1 12 5.500V20a2 2 0 0 0-2-2H5zM19 4h-5.500A1.500 1.500 0 0 0 12 5.500V20a2 2 0 0 1 2-2h5z',
  pulse: 'M3 12h4l2.500-6 4 12L16 12h5',
};

export function icon(name, size = 20) {
  return s('svg', { viewBox: '0 0 24 24', width: size, height: size, class: 'icon', 'aria-hidden': 'true' }, s('path', { d: ICONS[name] }));
}

/** Changes which icon an existing icon element shows. */
export const setIcon = (el, name) => el.firstChild.setAttribute('d', ICONS[name]);

export function button(label, onclick, { kind = 'secondary', icon: ic, ...rest } = {}) {
  return h('button', { type: 'button', class: `btn ${kind}`, onclick, ...rest }, ic && icon(ic, 17), label);
}

export function toast(text, kind = 'ok') {
  const t = h('div', { class: `toast ${kind}` }, icon(kind === 'ok' ? 'check' : 'alert', 17), text);
  const box = document.getElementById('toasts');
  if (kind === 'ok') for (const old of box.querySelectorAll('.ok')) old.remove();
  box.append(t);
  // Shown again each time, so it always sits above an open dialog.
  if (box.matches(':popover-open')) box.hidePopover();
  box.showPopover();
  setTimeout(() => { t.remove(); if (!box.childElementCount) box.hidePopover(); }, kind === 'ok' ? 4500 : 8000);
}

/** Runs a call to the main process and shows expected problems in words. */
export async function attempt(promise) {
  let r;
  try {
    r = await promise;
  } catch {
    toast('Something went wrong. Diagnostics has the details.', 'bad');
    return null;
  }
  if (r?.error) {
    toast(`${r.error.title}. ${r.error.detail}`, 'bad');
    return null;
  }
  return r ?? true;
}

/** Modal dialog. `build(close)` returns the content; resolves with close(value). */
export function modal(title, build, { wide = false } = {}) {
  return new Promise((resolve) => {
    let value = null;
    const close = (v = null) => { value = v; d.close(); };
    const body = h('div', { class: 'modal-body' });
    const d = h('dialog', { class: `modal${wide ? ' wide' : ''}`, 'aria-label': title, onclose: () => { d.remove(); resolve(value); } }, h('h2', {}, title), body);
    const fill = (...nodes) => body.replaceChildren(...nodes.flat().filter(Boolean));
    fill(build(close, fill));
    document.body.append(d);
    d.showModal();
  });
}

export function confirm(title, paragraphs, yes, { danger = false, no = 'Cancel' } = {}) {
  return modal(title, (close) => [
    ...paragraphs.map((p) => h('p', {}, p)),
    h('div', { class: 'actions' }, button(no, () => close(false)), button(yes, () => close(true), { kind: danger ? 'danger' : 'primary', autofocus: true })),
  ]).then(Boolean);
}

// --- Formatting -------------------------------------------------------------

export function rate(bytesPerSecond) {
  if (bytesPerSecond === null || bytesPerSecond === undefined) return '-- Mbps';
  const bits = bytesPerSecond * 8;
  if (bits < 1e6) return `${Math.round(bits / 1e3)} kbps`;
  if (bits < 1e9) return `${(bits / 1e6).toFixed(bits < 1e8 ? 1 : 0)} Mbps`;
  return `${(bits / 1e9).toFixed(2)} Gbps`;
}

export function bytes(n) {
  if (n === null || n === undefined) return '--';
  const u = ['B', 'KB', 'MB', 'GB', 'TB'];
  let i = 0;
  while (n >= 1000 && i < 4) { n /= 1000; i++; }
  return `${n.toFixed(i && n < 100 ? 1 : 0)} ${u[i]}`;
}

export function clock(ms) {
  const t = Math.max(0, Math.floor(ms / 1000));
  const p = (x) => String(x).padStart(2, '0');
  return `${p(Math.floor(t / 3600))}:${p(Math.floor(t / 60) % 60)}:${p(t % 60)}`;
}

export function when(ts) {
  if (!ts) return 'Never';
  const d = new Date(ts);
  const time = d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  const day = new Date(); day.setHours(0, 0, 0, 0);
  if (ts >= day.getTime()) return `Today, ${time}`;
  if (ts >= day.getTime() - 864e5) return `Yesterday, ${time}`;
  return `${d.toLocaleDateString([], { day: 'numeric', month: 'short', year: 'numeric' })}, ${time}`;
}

export const TYPE_LABEL = { 'self-hosted': 'Self-hosted', remote: 'Remote' };
export const latencyText = (v) => (v === null || v === undefined ? '-- ms' : `${v < 10 ? v.toFixed(1) : Math.round(v)} ms`);
