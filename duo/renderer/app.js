import { h, icon, attempt, modal, button, toast } from './ui.js';
import { overview } from './overview.js';
import { connections, servers, settings, diagnostics, about } from './pages.js';
import { wizard } from './wizard.js';
import { markdown } from './markdown.js';

const duo = window.duo;
const PAGES = { overview, connections, servers, settings, diagnostics, about };
const NAV = [['overview', 'home', 'Overview'], ['connections', 'link', 'Connections'], ['servers', 'servers', 'Servers'], ['settings', 'gear', 'Settings'], ['about', 'info', 'About']];
const NETWORK_KEYS = ['killSwitch', 'dnsMode', 'customDns', 'ipv6Mode'];

const ctx = {
  data: await duo.state(),
  samples: [],
  needsReconnect: false,
  modeChoice: null,
  go,
  selected() {
    const p = ctx.data.profiles.find((x) => x.isSelected);
    return p && p.type === ctx.mode() ? p : null;
  },
  mode() {
    return ctx.modeChoice ?? ctx.data.profiles.find((x) => x.isSelected)?.type ?? 'self-hosted';
  },
  async setMode(type) {
    ctx.modeChoice = type;
    const list = ctx.data.profiles.filter((p) => p.type === type);
    const next = list.find((p) => p.isSelected) ?? list.find((p) => p.isDefault) ?? list[0];
    if (next) await ctx.select(next.id); else refresh();
  },
  select: (id) => attempt(duo.selectProfile(id)),
  async toggle() {
    const { state, phase } = ctx.data.vpn;
    if (state === 'disconnecting') return;
    if (['connected', 'connecting'].includes(state) || phase === 'blocked') { await attempt(duo.disconnect()); return; }
    if (!ctx.selected()) { ctx.wizard(ctx.data.profiles.length ? ctx.mode() : undefined); return; }
    await attempt(duo.connect());
  },
  async wizard(type) {
    const p = await wizard(ctx, type);
    if (p) { ctx.modeChoice = null; go('overview'); }
  },
  async guide(id) {
    const text = await attempt(duo.guide(id));
    if (!text) return;
    await modal(id === 'remote' ? 'Using a remote server' : 'Set up your own server', (close) => [
      h('div', { class: 'guide', tabIndex: 0, autofocus: true }, markdown(text.replace(/^# .*\r?\n/, '')),
        id === 'remote' && button('Open Proton VPN’s instructions', () => attempt(duo.openLink('protonConfigs')), { icon: 'link' })),
      h('div', { class: 'actions' }, button('Close', () => close()))], { wide: true });
  },
};

const main = document.getElementById('main');
const nav = document.getElementById('nav');
const status = document.getElementById('status-line');
let current = null;
let view = null;

nav.append(h('i', { class: 'pill' }), ...NAV.map(([id, ic, label]) => h('button', { type: 'button', data: { page: id }, onclick: () => go(id) }, icon(ic, 22), label)));
status.addEventListener('click', () => go('diagnostics'));

function go(id) {
  if (current === id) return;
  current = id;
  const at = NAV.findIndex(([page]) => page === id);
  nav.classList.toggle('none', at < 0);
  if (at >= 0) nav.style.setProperty('--at', at);
  for (const b of nav.querySelectorAll('button')) {
    const on = b.dataset.page === id;
    b.classList.toggle('active', on);
    if (on) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current');
  }
  view = PAGES[id](ctx);
  main.replaceChildren(view.el);
  refresh();
}

function refresh() {
  const { vpn, app, settings: st } = ctx.data;
  document.documentElement.dataset.animations = st.animations ? 'on' : 'off';
  document.documentElement.dataset.vpn = vpn.state;
  status.querySelector('.dot').className = `dot ${{ connected: 'on', connecting: 'busy', disconnecting: 'busy', error: 'bad' }[vpn.state] ?? 'idle'}`;
  status.querySelector('span').textContent = `v${app.version}`;
  view?.update();
}

duo.onVpn((vpn) => {
  const before = ctx.data.vpn;
  ctx.data.vpn = vpn;
  if (vpn.state === 'connected') {
    if (before.state !== 'connected') ctx.samples = [];
    if (vpn.stats && vpn.stats !== before.stats) {
      const now = Date.now();
      // One sample a second, whatever triggered this update.
      if (now - (ctx.sampledAt ?? 0) >= 900) {
        ctx.sampledAt = now;
        ctx.samples = [...ctx.samples, vpn.stats.rxRate + vpn.stats.txRate].slice(-60);
      }
    }
  } else ctx.needsReconnect = false;
  refresh();
});

duo.onData((data) => {
  const old = ctx.data.settings;
  if (ctx.data.vpn.state === 'connected' && NETWORK_KEYS.some((k) => JSON.stringify(old[k]) !== JSON.stringify(data.settings[k]))) ctx.needsReconnect = true;
  Object.assign(ctx.data, data);
  refresh();
});

setInterval(() => { if (!document.hidden) view?.tick?.(); }, 1000);

go('overview');
if (ctx.data.app.recovered) toast('Saved servers could not be decrypted on this PC and were set aside. Import them again.', 'bad');
