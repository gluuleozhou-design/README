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
    efficient: 'Sleeps between clicks; lowest CPU. Due clicks are batched.',
    balanced: 'Hi‑res sleep + short spin. Accurate with low CPU.',
    exact: 'Spins the last 2.5 ms on a time‑critical thread.',
  };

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
    $('#cps-hint').textContent = ' · ' + fmtInterval(S.intervalMs) + ' delay';
    let rest = S.intervalMs;
    const h = Math.floor(rest / 3600000); rest -= h * 3600000;
    const m = Math.floor(rest / 60000); rest -= m * 60000;
    const s = Math.floor(rest / 1000); rest -= s * 1000;
    setVal($('#in-h'), String(h));
    setVal($('#in-m'), String(m));
    setVal($('#in-s'), String(s));
    setVal($('#in-ms'), fmtNum(rest, 3));

    // Hotkey
    if (!capturing) $('#btn-hotkey').textContent = S.hotkey.label;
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
      ? `Each gap varies ±${Math.round(S.jitterPct)}% (${fmtInterval(S.intervalMs * (1 - S.jitterPct / 100))} – ${fmtInterval(S.intervalMs * (1 + S.jitterPct / 100))}).`
      : 'Humanize timing. Off.';

    setVal($('#in-hold'), fmtNum(S.holdMs, 3));
    $('#precision-desc').textContent = PRECISION_DESC[S.precision];

    // Position
    $('#pos-line').classList.toggle('disabled', S.position.mode !== 'fixed');
    setVal($('#in-x'), String(S.position.x));
    setVal($('#in-y'), String(S.position.y));

    // Stop
    $('#stop-line').classList.toggle('disabled', S.stop.mode === 'never');
    $('#stop-count-wrap').style.display = S.stop.mode === 'time' ? 'none' : '';
    $('#stop-time-wrap').style.display = S.stop.mode === 'time' ? '' : 'none';
    setVal($('#in-stop-count'), String(S.stop.count));
    setVal($('#in-stop-time'), fmtNum(S.stop.seconds, 2));

    $('#in-guard').checked = S.guard;
    $('#in-ontop').checked = S.alwaysOnTop;

    renderFacts();
  }

  function renderFacts() {
    const rows = [
      ['Input', info.real ? 'Win32 SendInput (native)' : 'Simulation (not Windows)'],
      ['Timer', info.real ? (info.hiResTimer ? 'High‑resolution waitable timer' : 'Multimedia timer (1 ms)') : 'Atomics.wait'],
      ['Rate range', `${fmtNum(LIMITS.minCps, 3)} – ${fmtInt(LIMITS.maxCps)} CPS`],
      ['Runtime', `Electron ${meta.electron || ''} · Chromium ${(meta.chrome || '').split('.')[0]}`],
    ];
    $('#facts').innerHTML = '';
    for (const [k, v] of rows) {
      const d = document.createElement('div');
      d.className = 'fact';
      const kk = document.createElement('div'); kk.className = 'fact-k'; kk.textContent = k;
      const vv = document.createElement('div'); vv.className = 'fact-v'; vv.textContent = v;
      d.append(kk, vv);
      $('#facts').appendChild(d);
    }
    if (meta.version) $('#about-ver').textContent = 'Version ' + meta.version;
  }

  // ---- status ---------------------------------------------------------------
  function setRunning(on) {
    on = !!on;
    running = on;
    $('#btn-start').classList.toggle('running', on);
    $('#btn-start .start-label').textContent = on ? 'Stop' : 'Start';
    document.body.classList.toggle('running-ui', on);
    setStatus(on ? 'running' : 'ready');
    if (!on) $('#meter-text').textContent = lastClicks ? `${fmtInt(lastClicks)} clicks` : '';
  }

  function setStatus(kind, text) {
    const st = $('.status');
    st.classList.remove('running', 'guarded', 'error');
    if (kind !== 'ready') st.classList.add(kind);
    $('#status-text').textContent = text || ({ running: 'Clicking', guarded: 'Over NOVA', error: 'Error', ready: 'Ready' })[kind];
  }

  let lastClicks = 0;
  function onStats(st) {
    lastClicks = st.clicks;
    if (st.final) {
      $('#meter-text').textContent = st.clicks ? `${fmtInt(st.clicks)} clicks` : '';
      return;
    }
    if (!running) return;
    $('#meter-text').textContent = `${fmtCps(st.cps)} CPS · ${fmtInt(st.clicks)}`;
    if (st.guarded) setStatus('guarded');
    else setStatus('running');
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
      menu.style.top = r.bottom + 6 + 'px';
      menu.style.width = r.width + 'px';
      sel.classList.add('open');
      menu.classList.add('open');
      highlight(opts().findIndex((o) => o.dataset.value === S.button));
    };
    const close = () => { sel.classList.remove('open'); menu.classList.remove('open'); };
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
      if (Number.isNaN(v) || v < 0) { render(); return; }
      if (v > 0 && v * 2 > S.intervalMs) toast('Hold is longer than half the interval — the real rate will be lower.');
      patch({ holdMs: v });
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
    const mods = { ctrl: false, shift: false, alt: false };

    function begin() {
      if (capturing) return;
      capturing = true;
      api.hotkeyCapture(true);
      box.classList.add('capturing');
      box.textContent = 'Press a key…  (Esc to cancel)';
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
        toast(`${k.name} is the button NOVA clicks — pick a different hotkey.`, true);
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
        box.textContent = labelOf('…', mods);
        return;
      }
      const k = window.NovaKeys.fromCode(e.code);
      if (!k) { toast('That key can’t be used as a hotkey.', true); return; }
      commit(k, { ctrl: e.ctrlKey, shift: e.shiftKey, alt: e.altKey });
    }
    function onMouse(e) {
      if (e.button === 0 && e.target === box) return; // the click that opened capture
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
    $$('.nav-item').forEach((n) => {
      // Chamfered outline matching the active background shape.
      const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
      svg.setAttribute('class', 'nav-outline');
      svg.setAttribute('viewBox', '0 0 246 90');
      svg.setAttribute('preserveAspectRatio', 'none');
      svg.innerHTML = '<path d="M0 .5 H223.5 L245.5 22.5 V67.5 L223.5 89.5 H0" />';
      n.prepend(svg);
      n.addEventListener('click', () => {
        $$('.nav-item').forEach((x) => x.classList.toggle('active', x === n));
        $$('.page').forEach((p) => p.classList.toggle('active', p.id === 'page-' + n.dataset.page));
      });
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
    setRunning(st.running);
    if (st.platform !== 'win32') toast('Simulation mode: clicks are only sent on Windows.');
  }

  boot();
})();
