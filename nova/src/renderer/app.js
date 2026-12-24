'use strict';
// NOVA renderer: binds the UI to settings and engine state.
(function () {
  const $ = (s) => document.querySelector(s);
  const $$ = (s) => Array.from(document.querySelectorAll(s));
  const api = window.nova;

  let S = null; // current settings (authoritative copy comes from main)
  let LIMITS = { minCps: 0.001, maxCps: 50000, minIntervalMs: 0.02, maxIntervalMs: 1e6, maxHoldMs: 10000 };
  let running = false;
  let info = { backend: 'loading', real: false, hiResTimer: false };
  let meta = {};
  let capturing = false;

  const BUTTON_LABEL = { left: 'Left Click', right: 'Right Click', middle: 'Middle Click', x1: 'Mouse 4 (Back)', x2: 'Mouse 5 (Forward)' };
  const PRECISION_DESC = {
    efficient: 'Lowest CPU use, slightly looser timing.',
    balanced: 'Accurate timing with low CPU use.',
    exact: 'Tightest timing, uses more CPU.',
  };
  const AUTO_HOLD_MS = 25; // keep in step with clicker-worker.js
  function pressDesc() {
    if (S.pressMode === 'instant') return 'Down and up at once. Games may miss it.';
    if (S.pressMode === 'custom') {
      const most = 1000 / (S.holdMs * 1.7);
      return most < cpsOf(S.intervalMs) * S.clickType ? `Too long for this CPS. Limits it to about ${fmtNum(most, 0)}.` : 'Held for the time you set.';
    }
    const ms = Math.min(AUTO_HOLD_MS, S.intervalMs / (2 * S.clickType));
    return ms < 1 ? 'Instant at this speed. Too fast for games.' : `Held ${fmtNum(ms, 1)} ms so games notice it.`;
  }

  // ---- formatting -----------------------------------------------------------
  function fmtNum(n, maxDec) {
    if (!Number.isFinite(n)) return '';
    const s = n.toFixed(maxDec);
    return s.includes('.') ? s.replace(/0+$/, '').replace(/\.$/, '') : s;
  }
  const cpsOf = (ms) => 1000 / ms;
  function fmtCps(cps) {
    if (cps >= 100) return fmtNum(cps, 1);
    if (cps >= 1) return fmtNum(cps, 2);
    return fmtNum(cps, 4);
  }
  function fmtInt(n) { return Math.round(n).toLocaleString('en-US'); }
  function fmtInterval(ms) {
    if (ms < 1) return fmtNum(ms * 1000, 1) + ' µs';
    if (ms < 1000) return fmtNum(ms, 3) + ' ms';
    return fmtNum(ms / 1000, 3) + ' s';
  }
  function parseNum(str) {
    if (typeof str !== 'string') return NaN;
    const t = str.replace(/[,\s_]/g, '').replace(/^\+/, '');
    if (t === '') return NaN;
    return Number(t);
  }

  // ---- toast ----------------------------------------------------------------
  let toastTimer = null;
  function toast(msg, isErr) {
    const el = $('#toast');
    el.textContent = msg;
    el.classList.toggle('err', !!isErr);
    el.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove('show'), isErr ? 5000 : 2600);
  }

  // ---- settings round-trip --------------------------------------------------
  async function patch(p) {
    S = await api.setSettings(p);
    render();
  }

  // ---- render -----------------------------------------------------------------
  function setVal(el, v) {
    if (document.activeElement === el) return; // don't fight the user while typing
    el.value = v;
  }

  function get(obj, path) {
    return path.split('.').reduce((o, k) => (o ? o[k] : undefined), obj);
  }

  function render() {
    if (!S) return;
    // Click mode
    $('#sel-button .select-value').textContent = BUTTON_LABEL[S.button];
    $$('#sel-button-menu .opt').forEach((o) => o.classList.toggle('sel', o.dataset.value === S.button));

    // CPS + interval
    const cps = cpsOf(S.intervalMs);
    setVal($('#in-cps'), fmtCps(cps));
    $('#cps-hint').textContent = `Every ${S.intervalMs >= 1 && S.intervalMs < 1000 ? fmtNum(S.intervalMs, 1) + ' ms' : fmtInterval(S.intervalMs)}.`;
    let rest = S.intervalMs;
    const h = Math.floor(rest / 3600000); rest -= h * 3600000;
    const m = Math.floor(rest / 60000); rest -= m * 60000;
    const s = Math.floor(rest / 1000); rest -= s * 1000;
    setVal($('#in-h'), String(h));
    setVal($('#in-m'), String(m));
    setVal($('#in-s'), String(s));
    setVal($('#in-ms'), fmtNum(rest, 3));

    // Hotkey
    if (!capturing) $('#hotkey-label').textContent = S.hotkey.label;
    $('#in-hotkey-enabled').checked = S.hotkey.enabled;
    $('#hotkey-desc').textContent = S.hotkey.mode === 'hold' ? 'Hold the hotkey to click.' : 'Set a hotkey to toggle.';

    // Segmented controls
    $$('.seg').forEach((seg) => {
      const v = String(get(S, seg.dataset.key));
      seg.querySelectorAll('button').forEach((b) => b.classList.toggle('on', b.dataset.value === v));
    });

    // Randomization
    const j = $('#in-jitter');
    if (document.activeElement !== j) j.value = S.jitterPct;
    j.style.setProperty('--p', (S.jitterPct / 90) * 100 + '%');
    $('#jitter-val').textContent = Math.round(S.jitterPct) + '%';
    $('#jitter-desc').textContent = S.jitterPct > 0
      ? `${fmtInterval(S.intervalMs * (1 - S.jitterPct / 100))} to ${fmtInterval(S.intervalMs * (1 + S.jitterPct / 100))} between clicks.`
      : 'Off. Every gap is the same.';

    setVal($('#in-hold'), fmtNum(S.holdMs, 2));
    $('#hold-wrap').classList.toggle('off', S.pressMode !== 'custom');
    $('#press-desc').textContent = pressDesc();
    $('#precision-desc').textContent = PRECISION_DESC[S.precision];

    // Position
    $('#pos-line').classList.toggle('off', S.position.mode !== 'fixed');
    setVal($('#in-x'), String(S.position.x));
    setVal($('#in-y'), String(S.position.y));

    // Stop
    $('#stop-count-wrap').classList.toggle('off', S.stop.mode !== 'count');
    $('#stop-time-wrap').classList.toggle('off', S.stop.mode !== 'time');
    setVal($('#in-stop-count'), String(S.stop.count));
    setVal($('#in-stop-time'), fmtNum(S.stop.seconds, 2));

    $('#in-guard').checked = S.guard;
    $('#in-ontop').checked = S.alwaysOnTop;

    renderFacts();
  }

  function renderFacts() {
    const rows = [
      ['Version', meta.version || ''],
      ['Input', info.real ? 'Windows SendInput' : 'Simulation (not Windows)'],
      ['Timer', info.real ? (info.hiResTimer ? 'High-resolution (under 1 ms)' : 'Standard (1 ms)') : 'Simulated'],
      ['Range', `${fmtNum(LIMITS.minCps, 3)} to ${fmtInt(LIMITS.maxCps)} CPS`],
      ['Rights', meta.elevated ? 'Administrator' : 'Standard user'],
    ];
    $('#facts').replaceChildren(...rows.flatMap(([k, v]) => {
      const dt = document.createElement('dt'), dd = document.createElement('dd');
      dt.textContent = k; dd.textContent = v;
      return [dt, dd];
    }));
  }

  // ---- status & telemetry -----------------------------------------------------
  function setRunning(on) {
    running = !!on;
    $('#btn-start .start-label').textContent = running ? 'Stop' : 'Start';
    document.body.classList.toggle('running-ui', running);
    window.NovaScene.setRunning(running);
    setStatus(running ? 'running' : 'ready');
    if (running) history.length = 0;
    drawGraph();
  }

  const STATUS = { running: 'Clicking', guarded: 'Move off NOVA', error: 'Blocked', ready: 'Ready' };
  function setStatus(kind) {
    $('#status').className = 'status' + (kind === 'ready' ? '' : ' ' + kind);
    $('#status-text').textContent = STATUS[kind];
  }

  function meter(cps, clicks) {
    const b = document.createElement('b');
    b.textContent = cps === null ? fmtInt(clicks) : fmtCps(cps);
    $('#meter-text').replaceChildren(b, cps === null ? ' clicks last run' : ` CPS, ${fmtInt(clicks)} clicks`);
  }

  function onStats(st) {
    if (st.final) {
      if (st.clicks) meter(null, st.clicks); else $('#meter-text').textContent = '';
      return;
    }
    if (!running) return;
    meter(st.cps, st.clicks);
    history.push(st.cps);
    if (history.length > 32) history.shift();
    if (document.hasFocus()) drawGraph();
    setStatus(st.refused ? 'error' : st.guarded ? 'guarded' : 'running');
  }

  // Idle: the small bars from the design. Running: the last seconds of CPS.
  const history = [];
  function drawGraph() {
    const c = $('#graph'), k = Math.max(1, window.devicePixelRatio || 1), W = 96, H = 24;
    if (c.width !== Math.round(W * k)) { c.width = Math.round(W * k); c.height = Math.round(H * k); }
    const g = c.getContext('2d');
    g.setTransform(k, 0, 0, k, 0, 0);
    g.clearRect(0, 0, W, H);
    const fill = g.createLinearGradient(0, 0, 0, H);
    fill.addColorStop(0, '#f1efff'); fill.addColorStop(1, running ? '#8f85ea' : '#8d8ba6');
    g.fillStyle = fill;
    if (!running) {
      [8, 13, 23, 17, 13].forEach((h, i) => g.fillRect(W - 25 + i * 5.4, H - h, 3.2, h));
      return;
    }
    const top = Math.max(1000 / S.intervalMs * S.clickType, ...history) * 1.06;
    history.forEach((v, i) => {
      const h = Math.max(1.5, (v / top) * H);
      g.globalAlpha = 0.3 + 0.7 * (i + 1) / history.length;
      g.fillRect(W - (history.length - i) * 3, H - h, 2, h);
    });
    g.globalAlpha = 1;
  }

  // Which program the clicks will go to, and whether Windows will let them in.
  const PRETTY = { 'robloxplayerbeta.exe': 'Roblox', 'javaw.exe': 'Minecraft (Java)', 'minecraft.windows.exe': 'Minecraft' };
  let target = null;
  function renderTarget(t) {
    target = t;
    const el = $('#target');
    el.classList.toggle('warn', !!(t && t.needsAdmin));
    $('#btn-admin').hidden = !(t && t.needsAdmin);
    if (!t || !(t.exe || t.title)) { el.textContent = ''; return; }
    const exe = (t.exe || '').toLowerCase();
    const isMc = exe !== 'javaw.exe' || /minecraft/i.test(t.title);
    const name = (isMc && PRETTY[exe]) || t.title || t.exe;
    const b = document.createElement('b');
    b.textContent = name;
    el.title = [t.title, t.exe].filter(Boolean).join('\n');
    el.replaceChildren(t.needsAdmin ? 'Runs as admin: ' : 'Last app: ', b);
  }

  // ---- custom select ----------------------------------------------------------
  function initSelect() {
    const sel = $('#sel-button');
    const menu = sel.querySelector('.select-menu');
    menu.id = 'sel-button-menu';
    document.body.appendChild(menu); // portal: escape the clipped card
    let hl = -1;
    const opts = () => Array.from(menu.querySelectorAll('.opt'));
    const highlight = (i) => {
      const o = opts();
      hl = (i + o.length) % o.length;
      o.forEach((x, k) => x.classList.toggle('hl', k === hl));
    };
    const open = () => {
      const r = sel.getBoundingClientRect();
      menu.style.left = r.left + 'px';
      menu.style.top = r.bottom + 5 + 'px';
      menu.style.width = r.width + 'px';
      sel.classList.add('open');
      sel.setAttribute('aria-expanded', 'true');
      menu.classList.add('open');
      highlight(opts().findIndex((o) => o.dataset.value === S.button));
    };
    const close = () => { sel.classList.remove('open'); sel.setAttribute('aria-expanded', 'false'); menu.classList.remove('open'); };
    const choose = (v) => { close(); if (v !== S.button) patch({ button: v }); };
    sel.addEventListener('click', (e) => {
      e.stopPropagation();
      menu.classList.contains('open') ? close() : open();
    });
    menu.addEventListener('click', (e) => {
      const o = e.target.closest('.opt');
      if (o) { e.stopPropagation(); choose(o.dataset.value); }
    });
    sel.addEventListener('keydown', (e) => {
      const isOpen = menu.classList.contains('open');
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        if (isOpen && hl >= 0) choose(opts()[hl].dataset.value); else open();
      } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault();
        if (!isOpen) open();
        highlight(hl + (e.key === 'ArrowDown' ? 1 : -1));
      } else if (e.key === 'Escape') close();
    });
    document.addEventListener('click', close);
    window.addEventListener('blur', close);
  }

  // ---- numeric inputs ---------------------------------------------------------
  function commitOnEnter(el, commit) {
    el.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') { e.preventDefault(); el.blur(); }
      if (e.key === 'Escape') { el.blur(); render(); }
    });
    el.addEventListener('blur', () => { commit(); setTimeout(render, 0); });
  }

  function clampCps(c) { return Math.min(LIMITS.maxCps, Math.max(LIMITS.minCps, c)); }

  function setCps(c) {
    if (!Number.isFinite(c) || c <= 0) { toast('Enter a CPS above 0.', true); render(); return; }
    const cc = clampCps(c);
    if (cc !== c) toast(`CPS limited to ${fmtCps(cc)}.`);
    patch({ intervalMs: 1000 / cc });
  }

  function cpsStep(dir, e) {
    const cur = cpsOf(S.intervalMs);
    let step = e && (e.ctrlKey || e.metaKey) ? 100 : e && e.shiftKey ? 10 : e && e.altKey ? 0.1 : 1;
    if (cur >= 1000 && step === 1) step = 10;
    let next = dir > 0 ? Math.floor(cur / step + 1e-9) * step + step : Math.ceil(cur / step - 1e-9) * step - step;
    if (next <= 0) next = cur > 1 ? 1 : Math.max(LIMITS.minCps, cur / 2);
    setCps(Number(next.toFixed(4)));
  }

  function initInputs() {
    const cps = $('#in-cps');
    commitOnEnter(cps, () => {
      const v = parseNum(cps.value);
      if (Number.isNaN(v)) { render(); return; }
      if (Math.abs(v - cpsOf(S.intervalMs)) > 1e-9) setCps(v);
    });
    cps.addEventListener('keydown', (e) => {
      if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
        e.preventDefault();
        cpsStep(e.key === 'ArrowUp' ? 1 : -1, e);
        cps.blur();
      }
    });
    $('.spin').addEventListener('wheel', (e) => {
      e.preventDefault();
      cpsStep(e.deltaY < 0 ? 1 : -1, e);
    }, { passive: false });
    $$('.spin-btn').forEach((b) => b.addEventListener('mousedown', (e) => {
      e.preventDefault();
      const dir = Number(b.dataset.dir);
      cpsStep(dir, e);
      // press-and-hold auto-repeat
      let delay = 380;
      let t;
      const rep = () => { cpsStep(dir, e); delay = Math.max(40, delay * 0.82); t = setTimeout(rep, delay); };
      t = setTimeout(rep, delay);
      const up = () => { clearTimeout(t); window.removeEventListener('mouseup', up); };
      window.addEventListener('mouseup', up);
    }));

    // h / m / s / ms interval
    const commitInterval = () => {
      const h = parseNum($('#in-h').value) || 0;
      const m = parseNum($('#in-m').value) || 0;
      const s = parseNum($('#in-s').value) || 0;
      const ms = parseNum($('#in-ms').value) || 0;
      const total = h * 3600000 + m * 60000 + s * 1000 + ms;
      if (!(total > 0)) { toast('Interval must be greater than 0.', true); render(); return; }
      const clamped = Math.min(LIMITS.maxIntervalMs, Math.max(LIMITS.minIntervalMs, total));
      if (clamped !== total) toast(`Interval limited to ${fmtInterval(clamped)}.`);
      if (Math.abs(clamped - S.intervalMs) > 1e-12) patch({ intervalMs: clamped });
    };
    ['#in-h', '#in-m', '#in-s', '#in-ms'].forEach((id) => commitOnEnter($(id), commitInterval));

    const hold = $('#in-hold');
    commitOnEnter(hold, () => {
      const v = parseNum(hold.value);
      if (Number.isNaN(v) || v <= 0) { render(); return; }
      if (v * 1.7 > S.intervalMs) toast('That hold is too long for this CPS, so the real rate will be lower.');
      patch({ holdMs: Math.max(1, v) });
    });

    const jit = $('#in-jitter');
    jit.addEventListener('input', () => {
      jit.style.setProperty('--p', (jit.value / 90) * 100 + '%');
      $('#jitter-val').textContent = jit.value + '%';
    });
    jit.addEventListener('change', () => patch({ jitterPct: Number(jit.value) }));

    const posCommit = () => {
      const x = parseNum($('#in-x').value), y = parseNum($('#in-y').value);
      if (Number.isNaN(x) || Number.isNaN(y)) { render(); return; }
      patch({ position: { x: Math.round(x), y: Math.round(y) } });
    };
    commitOnEnter($('#in-x'), posCommit);
    commitOnEnter($('#in-y'), posCommit);

    commitOnEnter($('#in-stop-count'), () => {
      const v = parseNum($('#in-stop-count').value);
      if (Number.isNaN(v) || v < 1) { render(); return; }
      patch({ stop: { count: Math.round(v) } });
    });
    commitOnEnter($('#in-stop-time'), () => {
      const v = parseNum($('#in-stop-time').value);
      if (Number.isNaN(v) || v <= 0) { render(); return; }
      patch({ stop: { seconds: v } });
    });

    // Segmented controls
    $$('.seg').forEach((seg) => seg.addEventListener('click', (e) => {
      const b = e.target.closest('button');
      if (!b) return;
      const key = seg.dataset.key;
      let v = b.dataset.value;
      if (key === 'clickType') v = Number(v);
      const [a, c] = key.split('.');
      patch(c ? { [a]: { [c]: v } } : { [a]: v });
    }));

    $('#in-hotkey-enabled').addEventListener('change', (e) => patch({ hotkey: { enabled: e.target.checked } }));
    $('#in-guard').addEventListener('change', (e) => patch({ guard: e.target.checked }));
    $('#in-ontop').addEventListener('change', (e) => patch({ alwaysOnTop: e.target.checked }));

    $('#btn-pick').addEventListener('click', () => api.pickStart());
    api.onPickResult((r) => {
      if (r && r.ok) {
        patch({ position: { mode: 'fixed', x: r.x, y: r.y } });
        toast(`Position set to ${r.x}, ${r.y}.`);
      }
    });

    $('#btn-reset').addEventListener('click', async () => {
      S = await api.resetSettings();
      render();
      toast('Settings restored to defaults.');
    });
  }

  // ---- hotkey capture ---------------------------------------------------------
  function initHotkey() {
    const box = $('#btn-hotkey');
    const label = $('#hotkey-label');
    const mods = { ctrl: false, shift: false, alt: false };

    function begin() {
      if (capturing) return;
      capturing = true;
      api.hotkeyCapture(true);
      box.classList.add('capturing');
      label.textContent = 'Press a key, or Esc';
      window.addEventListener('keydown', onKey, true);
      window.addEventListener('mousedown', onMouse, true);
      window.addEventListener('blur', cancel);
    }
    function end() {
      capturing = false;
      api.hotkeyCapture(false);
      box.classList.remove('capturing');
      window.removeEventListener('keydown', onKey, true);
      window.removeEventListener('mousedown', onMouse, true);
      window.removeEventListener('blur', cancel);
      render();
    }
    function cancel() { end(); }
    function labelOf(name, m) {
      return [m.ctrl && 'Ctrl', m.shift && 'Shift', m.alt && 'Alt', name].filter(Boolean).join(' + ');
    }
    function commit(k, m) {
      const btnVk = window.NovaKeys.buttonVk(S.button);
      if (k.vk === btnVk) {
        toast(`${k.name} is the button NOVA clicks. Pick a different hotkey.`, true);
        end();
        return;
      }
      const hk = { vk: k.vk, ctrl: m.ctrl, shift: m.shift, alt: m.alt, label: labelOf(k.name, m) };
      end();
      patch({ hotkey: hk });
      toast(`Hotkey set to ${hk.label}.`);
    }
    function onKey(e) {
      e.preventDefault();
      e.stopPropagation();
      if (e.code === 'Escape') { cancel(); return; }
      if (window.NovaKeys.isModifier(e.code)) {
        mods.ctrl = e.ctrlKey; mods.shift = e.shiftKey; mods.alt = e.altKey;
        label.textContent = labelOf('…', mods);
        return;
      }
      const k = window.NovaKeys.fromCode(e.code);
      if (!k) { toast('That key can’t be used as a hotkey.', true); return; }
      commit(k, { ctrl: e.ctrlKey, shift: e.shiftKey, alt: e.altKey });
    }
    function onMouse(e) {
      if (e.button === 0 && box.contains(e.target)) return; // the click that opened capture
      const k = window.NovaKeys.fromMouse(e.button);
      e.preventDefault();
      e.stopPropagation();
      if (k) commit(k, { ctrl: e.ctrlKey, shift: e.shiftKey, alt: e.altKey });
      else cancel();
    }
    box.addEventListener('click', (e) => { e.stopPropagation(); begin(); });
    box.addEventListener('auxclick', (e) => e.preventDefault());
  }

  // ---- navigation & window ----------------------------------------------------
  function initChrome() {
    const items = $$('.nav-item');
    items.forEach((n, i) => n.addEventListener('click', () => {
      items.forEach((x) => {
        x.classList.toggle('active', x === n);
        if (x === n) x.setAttribute('aria-current', 'page'); else x.removeAttribute('aria-current');
      });
      $('#nav-glider').style.transform = `translateY(${i * 88}px)`;
      $$('.page').forEach((p) => p.classList.toggle('active', p.id === 'page-' + n.dataset.page));
    }));
    $('#btn-admin').addEventListener('click', async () => {
      if (!(await api.restartAsAdmin())) toast('NOVA was not restarted. Windows needs your approval for that.', true);
    });
    $('#btn-min').addEventListener('click', () => api.windowAction('minimize'));
    $('#btn-close').addEventListener('click', () => api.windowAction('close'));
    $('#btn-start').addEventListener('click', () => api.toggle());
    // Space/Enter on a focused Start button would be re-fired by the clicker
    // itself in some setups; keep it to explicit clicks.
    $('#btn-start').addEventListener('keydown', (e) => { if (e.key === ' ') e.preventDefault(); });
    document.addEventListener('dragstart', (e) => e.preventDefault());
  }

  // ---- boot -------------------------------------------------------------------
  async function boot() {
    initChrome();
    initSelect();
    initInputs();
    initHotkey();

    api.onState((st) => {
      setRunning(st.running);
      if (!st.running && st.reason === 'count') toast('Finished: click limit reached.');
      if (!st.running && st.reason === 'time') toast('Finished: time limit reached.');
    });
    api.onStats(onStats);
    api.onTarget(renderTarget);
    api.onInfo((i) => { info = i; renderFacts(); });
    api.onError((msg) => {
      setStatus('error');
      toast(String(msg).split('\n')[0].slice(0, 200), true);
    });

    const st = await api.getState();
    S = st.settings;
    LIMITS = st.limits;
    info = st.info;
    meta = st;
    render();
    renderTarget(st.target);
    setRunning(st.running);
    if (st.platform !== 'win32') toast('Simulation mode: clicks are only sent on Windows.');
  }

  boot();
})();
