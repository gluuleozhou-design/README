'use strict';
const { EventEmitter } = require('node:events');
const { VpnError, describe } = require('./errors');

const TIMING = {
  poll: 100,          // while waiting for the first handshake
  tick: 1000,         // statistics while the window is visible
  tickHidden: 5000,   // health check while it is not
  latency: 15000,
  latencyRetry: 3000,
  // WireGuard is silent when idle, so silence alone means nothing. DUO sends
  // one tiny packet and only calls the link dead if nothing at all comes back.
  // A live peer answers any packet within ten seconds (passive keepalive).
  quietIdle: 45000,   // no traffic at all for this long: check
  quietBusy: 12000,   // sending without receiving for this long: check
  answer: 15000,      // time allowed for a sign of life
  pokeEvery: 5000,
  backoff: [2000, 5000, 10000, 20000, 30000, 60000],
};

/**
 * Owns the VPN connection state. The rules that matter:
 *  - "connected" is only ever set after WireGuard reports a completed
 *    handshake with the server.
 *  - All numbers come from the WireGuard driver; unknown values are null.
 *
 * Emits 'state' (snapshot), 'connected' (id), 'ended' (session).
 */
class ConnectionManager extends EventEmitter {
  constructor({ helper, profiles, settings, ping, pathMtu, log = () => {}, timing = {} }) {
    super();
    this.helper = helper;
    this.profiles = profiles;
    this.settings = settings;
    this.ping = ping;
    this.pathMtu = pathMtu;
    this.mtu = 0; // largest packet size measured on this network, 0 = unknown
    this.log = log;
    this.t = { ...TIMING, ...timing };
    this.visible = true;
    this.gen = 0; // changes whenever the user's intent changes
    this.#reset('disconnected');
    helper.on('close', () => this.#helperLost());
  }

  #reset(state, error = null) {
    Object.assign(this, {
      state, error, phase: null, attempt: 0, retryAt: null, profileId: this.profileId ?? null,
      since: null, stats: null, latency: null, status: null, live: null,
    });
  }

  snapshot() {
    const s = this.status;
    return {
      state: this.state,
      phase: this.phase,
      attempt: this.attempt,
      retryAt: this.retryAt,
      error: this.error,
      profileId: this.profileId,
      since: this.since,
      stats: this.stats,
      latency: this.latency,
      tunnelActive: s?.state === 'running',
      routing: s?.routing ?? null,
      protection: s?.plan ? {
        fullTunnel: s.plan.fullTunnel,
        killSwitch: s.plan.killSwitch,
        dns: s.plan.dns ?? [],
        dnsProtected: s.plan.killSwitch || s.plan.dnsGuard,
        ipv6: s.plan.carriesIpv6 ? 'tunnel' : s.plan.ipv6Sinkhole || s.plan.killSwitch ? 'blocked' : s.plan.fullTunnel ? 'open' : 'split',
      } : null,
    };
  }

  #emit() { this.emit('state', this.snapshot()); }

  #set(patch) {
    Object.assign(this, patch);
    this.#emit();
  }

  #sleep(ms) {
    return new Promise((resolve) => {
      this.wake = resolve;
      this.timer = setTimeout(resolve, ms);
    });
  }

  #interrupt() {
    clearTimeout(this.timer);
    this.wake?.();
  }

  // --- User actions --------------------------------------------------------

  async connect(id) {
    const gen = ++this.gen;
    const inTunnel = this.status?.state === 'running';
    this.#interrupt();
    this.#endSession('switched');
    this.#reset('connecting');
    this.#set({ profileId: id, phase: 'service' });
    try {
      const { config } = this.#load(id);
      await this.#bringUp(gen, id, config, inTunnel);
    } catch (e) {
      if (gen !== this.gen) return;
      this.log(`connect failed: ${e.code ?? 'error'} ${e.message}`);
      await this.#downQuietly();
      if (gen !== this.gen) return;
      this.#reset('error', describe(e));
      this.#emit();
      return;
    }
    if (gen === this.gen) this.#monitor(gen);
  }

  async disconnect() {
    const gen = ++this.gen;
    this.#interrupt();
    if (this.state === 'disconnected') return;
    this.#endSession('user');
    this.#set({ state: 'disconnecting', phase: null, error: null, retryAt: null });
    try {
      // Starting the service on purpose: if it is gone, a fresh one still
      // finds and removes a leftover tunnel.
      await this.helper.ensure();
      await this.helper.request('down', undefined, 60000);
    } catch (e) {
      if (gen !== this.gen) return;
      this.log(`disconnect failed: ${e.code} ${e.message}`);
      this.#reset('error', describe(e.code === 'stop_failed' ? e : new VpnError('stop_failed')));
      this.#emit();
      return;
    }
    if (gen !== this.gen) return;
    this.#reset('disconnected');
    this.#emit();
  }

  /** After an app restart: pick up a tunnel that is still running. */
  async adopt() {
    if (this.state !== 'disconnected' || !(await this.helper.tryConnect())) return;
    const gen = ++this.gen;
    const s = await this.helper.request('status').catch(() => null);
    if (gen !== this.gen || !s || s.state !== 'running') return;
    if (!this.profiles.get(s.tag)) {
      await this.#downQuietly(); // Its profile was deleted; nobody could manage it.
      return;
    }
    this.log('resumed a running tunnel');
    this.#set({ state: 'connecting', phase: 'handshake', profileId: s.tag, status: s });
    try {
      await this.#awaitHandshake(gen, 0);
      if (gen === this.gen) this.#monitor(gen);
    } catch {
      if (gen !== this.gen) return;
      if (s.plan?.killSwitch) this.#lost(gen, 'silent');
      else this.connect(s.tag);
    }
  }

  setVisible(v) {
    if (this.visible === v) return;
    this.visible = v;
    if (v) this.#interrupt();
  }

  /** The network or power state changed: check the link right away. */
  nudge() {
    if (this.state === 'connected' && this.live) this.live.rxAt = Math.min(this.live.rxAt, Date.now() - this.t.quietIdle);
    this.#interrupt();
  }

  /** Stops all activity for good. Does not touch the tunnel. */
  dispose() {
    this.disposed = true;
    this.gen++;
    this.#interrupt();
    this.removeAllListeners();
  }

  // --- Connecting ----------------------------------------------------------

  #load(id) {
    if (!id || !this.profiles.get(id)) throw new VpnError('profile_missing');
    return { config: this.profiles.secret(id) };
  }

  async #bringUp(gen, id, config, inTunnel = false) {
    // Measured while the service starts. Not when switching servers: the
    // packets would go through the old tunnel and give the wrong answer.
    const measure = inTunnel ? null : this.#measureMtu(config);
    await this.helper.ensure();
    await measure;
    if (gen !== this.gen) throw new VpnError('cancelled');
    this.#set({ phase: 'tunnel' });
    const s = this.settings;
    this.status = await this.helper.request('up', {
      tag: id,
      config,
      killSwitch: s.get('killSwitch'),
      protectIpv6: s.get('ipv6Mode') === 'protect',
      dns: s.get('dnsMode') === 'custom' ? s.get('customDns') : [],
      mtu: this.mtu,
    }, 60000);
    if (gen !== this.gen) throw new VpnError('cancelled');
    this.#set({ phase: 'handshake' });
    await this.#awaitHandshake(gen, 0);
  }

  async #measureMtu(config) {
    try {
      this.mtu = (await this.pathMtu?.(config)) ?? 0;
    } catch {
      this.mtu = 0;
    }
  }

  async #awaitHandshake(gen, newerThan) {
    const deadline = Date.now() + this.settings.get('connectionTimeout') * 1000;
    let poked = Date.now();
    for (;;) {
      const s = await this.helper.request('status');
      if (gen !== this.gen) throw new VpnError('cancelled');
      this.status = s;
      if (s.state !== 'running') throw new VpnError(s.error?.code ?? 'engine_stopped', s.error?.message);
      if (s.lastHandshake > newerThan) return;
      if (Date.now() > deadline) throw new VpnError('no_handshake');
      if (Date.now() - poked > this.t.pokeEvery) {
        poked = Date.now();
        this.helper.request('poke').catch(() => {});
      }
      await this.#sleep(this.t.poll);
      if (gen !== this.gen) throw new VpnError('cancelled');
    }
  }

  // --- While connected -----------------------------------------------------

  async #monitor(gen) {
    const now = Date.now();
    const resumed = this.since !== null;
    this.live = { rx: this.status.rx, tx: this.status.tx, txAtRx: this.status.tx, at: this.status.now, rxAt: now, checkingSince: null, pingAt: 0 };
    this.stats = { rx: this.status.rx, tx: this.status.tx, rxRate: 0, txRate: 0, lastHandshake: this.status.lastHandshake };
    this.#set({
      state: 'connected', phase: null, error: null, attempt: 0, retryAt: null,
      since: this.since ?? (this.status.startedAt || now),
    });
    if (!resumed) this.emit('connected', this.profileId);

    while (gen === this.gen && this.state === 'connected') {
      this.#measureLatency(gen);
      await this.#sleep(this.visible ? this.t.tick : this.t.tickHidden);
      if (gen !== this.gen) return;
      let s;
      try {
        s = await this.helper.request('status');
      } catch {
        if (gen === this.gen && this.helper.connected) continue;
        return; // #helperLost takes over
      }
      if (gen !== this.gen) return;
      this.status = s;
      if (s.state !== 'running') { this.#lost(gen, 'stopped'); return; }
      this.#updateStats(s);
      if (this.#linkIsDead()) { this.#lost(gen, 'silent'); return; }
      this.#emit();
    }
  }

  #updateStats(s) {
    const l = this.live;
    const dt = (s.now - l.at) / 1000;
    if (dt > 0) {
      // Counters restart from zero if the adapter was recreated.
      const rate = (a, b) => Math.max(0, a - b) / dt;
      this.stats = { rx: s.rx, tx: s.tx, rxRate: rate(s.rx, l.rx), txRate: rate(s.tx, l.tx), lastHandshake: s.lastHandshake };
    }
    if (s.rx !== l.rx) Object.assign(l, { rxAt: Date.now(), txAtRx: s.tx, checkingSince: null });
    Object.assign(l, { rx: s.rx, tx: s.tx, at: s.now });
  }

  #linkIsDead() {
    const l = this.live;
    const now = Date.now();
    if (l.checkingSince !== null) return now - l.checkingSince > this.t.answer;
    const quiet = l.tx > l.txAtRx ? this.t.quietBusy : this.t.quietIdle;
    if (now - l.rxAt > quiet) {
      l.checkingSince = now;
      this.helper.request('poke').catch(() => {});
    }
    return false;
  }

  async #measureLatency(gen) {
    const l = this.live;
    if (!this.visible || !this.ping || l.pinging || Date.now() < l.pingAt) return;
    l.pinging = true;
    let r = null;
    try {
      const host = this.status.peers?.[0]?.endpoint?.replace(/:\d+$/, '').replace(/^\[|\]$/g, '');
      const targets = [...new Set([l.pingTarget, ...(this.status.probeTargets ?? []), host].filter(Boolean))];
      if (targets.length) r = await this.ping(targets);
      if (gen !== this.gen || l !== this.live) return;
      l.pingTarget = r?.target;
      this.#set({ latency: r ? r.rttMs : null });
    } finally {
      // One lost packet should not hide the ping for long. Some servers never
      // answer pings, though, so only the first two misses are retried early.
      l.pingMisses = r ? 0 : (l.pingMisses ?? 0) + 1;
      l.pingAt = Date.now() + (l.pingMisses === 1 || l.pingMisses === 2 ? this.t.latencyRetry : this.t.latency);
      l.pinging = false;
    }
  }

  // --- Losing and regaining the link ---------------------------------------

  async #lost(gen, why) {
    const blocked = why === 'silent' && Boolean(this.status?.plan?.killSwitch);
    const auto = this.settings.get('autoReconnect');
    this.log(`link lost (${why}), blocked=${blocked}, reconnect=${auto}`);
    this.latency = null;
    if (this.stats) this.stats = { ...this.stats, rxRate: 0, txRate: 0 };

    if (blocked) {
      // Taking the tunnel down would drop the kill switch and expose traffic.
      // Leave it up; WireGuard itself resumes when the server is back.
      this.#set(auto
        ? { state: 'connecting', phase: 'blocked' }
        : { state: 'error', phase: 'blocked', error: describe({ code: 'connection_blocked' }) });
      const rx = this.status.rx;
      while (gen === this.gen) {
        await this.#sleep(this.t.pokeEvery);
        if (gen !== this.gen) return;
        this.helper.request('poke').catch(() => {});
        let s;
        try { s = await this.helper.request('status'); } catch { if (!this.helper.connected) return; continue; }
        if (gen !== this.gen) return;
        this.status = s;
        if (s.state !== 'running') { this.#lost(gen, 'stopped'); return; }
        if (s.rx > rx) { this.#monitor(gen); return; }
      }
      return;
    }

    const id = this.profileId;
    await this.#downQuietly();
    if (gen !== this.gen) return;
    this.status = null;
    if (!auto) {
      this.#endSession('lost');
      this.#reset('error', describe({ code: why === 'stopped' ? 'engine_stopped' : 'connection_interrupted' }));
      this.#emit();
      return;
    }
    for (let n = 0; gen === this.gen; n++) {
      this.#set({ state: 'connecting', phase: 'reconnecting', attempt: n + 1, retryAt: null });
      try {
        await this.#bringUp(gen, id, this.#load(id).config);
        if (gen === this.gen) this.#monitor(gen);
        return;
      } catch (e) {
        if (gen !== this.gen) return;
        this.log(`reconnect ${n + 1} failed: ${e.code} ${e.message}`);
        await this.#downQuietly();
        if (gen !== this.gen) return;
        this.status = null;
        // Retrying cannot fix these.
        if (['invalid_config', 'dns_required', 'kill_switch_unsupported', 'profile_missing', 'helper_missing', 'helper_disabled', 'permission_denied'].includes(e.code)) {
          this.#endSession('lost');
          this.#reset('error', describe(e));
          this.#emit();
          return;
        }
      }
      const delay = this.t.backoff[Math.min(n, this.t.backoff.length - 1)];
      this.#set({ phase: 'waiting', retryAt: Date.now() + delay });
      await this.#sleep(delay);
    }
  }

  async #helperLost() {
    // Requests in flight fail by themselves; only a settled connection needs help.
    if (this.disposed || (this.state !== 'connected' && this.phase !== 'blocked')) return;
    const gen = this.gen;
    this.log('helper connection lost');
    try {
      await this.helper.ensure();
      const s = await this.helper.request('status');
      if (gen !== this.gen) return;
      this.status = s;
      if (s.state === 'running') { this.#monitor(gen); return; }
    } catch (e) {
      this.log(`helper restart: ${e.code}`);
    }
    if (gen === this.gen) this.#lost(gen, 'stopped');
  }

  async #downQuietly() {
    try {
      if (this.helper.connected) await this.helper.request('down', undefined, 60000);
    } catch (e) {
      this.log(`cleanup: ${e.code}`);
    }
  }

  #endSession(reason) {
    if (this.since === null) return;
    this.emit('ended', { profileId: this.profileId, start: this.since, end: Date.now(), rx: this.stats?.rx ?? null, tx: this.stats?.tx ?? null, reason });
    this.since = null;
  }
}

module.exports = { ConnectionManager, TIMING };
