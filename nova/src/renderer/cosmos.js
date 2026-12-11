'use strict';
// Decorative space visuals: animated black-hole logo and a twinkling starfield.
(function () {
  const dpr = Math.max(1, window.devicePixelRatio || 1);
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  function fit(canvas, w, h) {
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
    canvas.style.width = w + 'px';
    canvas.style.height = h + 'px';
    const ctx = canvas.getContext('2d');
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    return ctx;
  }

  // Deterministic PRNG so the sky looks the same on every launch.
  function rng(seed) {
    return function () {
      seed |= 0; seed = (seed + 0x6d2b79f5) | 0;
      let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  // ---- Starfield ------------------------------------------------------------
  const starCanvas = document.getElementById('stars');
  const W = 964, H = 604;
  const sctx = fit(starCanvas, W, H);
  const rand = rng(42);
  const stars = [];
  for (let i = 0; i < 230; i++) {
    stars.push({
      x: rand() * W,
      y: rand() * H,
      r: rand() < 0.92 ? 0.35 + rand() * 0.55 : 0.9 + rand() * 0.5,
      a: 0.12 + rand() * 0.5,
      tw: rand() < 0.3 ? 0.6 + rand() * 2.2 : 0,
      ph: rand() * Math.PI * 2,
    });
  }
  // Four-point sparkles placed like the reference.
  const sparkles = [
    { x: 476, y: 18, s: 5 }, { x: 852, y: 6, s: 7 }, { x: 698, y: 74, s: 4 },
    { x: 216, y: 448, s: 6 }, { x: 156, y: 486, s: 3.5 }, { x: 990 - 70, y: 300, s: 3 },
  ];

  function drawSparkle(ctx, x, y, s, a) {
    const g = ctx.createRadialGradient(x, y, 0, x, y, s * 2.2);
    g.addColorStop(0, `rgba(255,255,255,${a})`);
    g.addColorStop(1, 'rgba(200,196,255,0)');
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.arc(x, y, s * 2.2, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = `rgba(255,255,255,${a * 0.85})`;
    ctx.lineWidth = 0.8;
    ctx.beginPath();
    ctx.moveTo(x - s * 2.4, y); ctx.lineTo(x + s * 2.4, y);
    ctx.moveTo(x, y - s * 2.4); ctx.lineTo(x, y + s * 2.4);
    ctx.stroke();
  }

  function drawStars(t) {
    sctx.clearRect(0, 0, W, H);
    for (const s of stars) {
      const a = s.tw ? s.a * (0.55 + 0.45 * Math.sin(t * 0.001 * s.tw + s.ph)) : s.a;
      sctx.fillStyle = `rgba(226,224,255,${a})`;
      sctx.beginPath();
      sctx.arc(s.x, s.y, s.r, 0, Math.PI * 2);
      sctx.fill();
    }
    for (let i = 0; i < sparkles.length; i++) {
      const sp = sparkles[i];
      const a = 0.55 + 0.35 * Math.sin(t * 0.0012 + i * 1.7);
      drawSparkle(sctx, sp.x, sp.y, sp.s * 0.5, a);
    }
  }

  // ---- Black hole logo ------------------------------------------------------
  const logo = document.getElementById('logo');
  const LW = 172, LH = 112;
  const lctx = fit(logo, LW, LH);
  const cx = 80, cy = 58, R = 20;
  const tilt = -0.16;
  const flat = 0.24;
  const lr = rng(7);
  const parts = [];
  for (let i = 0; i < 280; i++) {
    const u = lr();
    const r = R * (1.28 + Math.pow(u, 1.6) * 2.7);
    parts.push({
      r,
      a: lr() * Math.PI * 2,
      w: 0.9 * Math.pow(R / r, 1.5), // Keplerian: inner orbits are faster
      len: 0.12 + lr() * 0.35,
      lw: 0.45 + lr() * 1.0,
      b: 0.35 + lr() * 0.65,
    });
  }

  function orbit(ctx, p, front) {
    const s = Math.sin(p.a);
    if (front ? s < 0 : s >= 0) return;
    const doppler = 0.55 + 0.45 * Math.cos(p.a + 0.6);
    const fade = Math.min(1, (p.r - R * 1.25) / (R * 0.4));
    const alpha = p.b * doppler * fade * (1.25 - (p.r - R) / (R * 3.2));
    if (alpha <= 0.02) return;
    ctx.strokeStyle = `rgba(232,230,255,${Math.min(1, alpha)})`;
    ctx.lineWidth = p.lw;
    ctx.beginPath();
    ctx.ellipse(cx, cy, p.r, p.r * flat, tilt, p.a - p.len, p.a);
    ctx.stroke();
  }

  function drawLogo(t, dt) {
    const ctx = lctx;
    ctx.clearRect(0, 0, LW, LH);
    ctx.save();
    ctx.globalCompositeOperation = 'lighter';

    // Ambient halo.
    let g = ctx.createRadialGradient(cx, cy, R * 0.8, cx, cy, R * 2.7);
    g.addColorStop(0, 'rgba(170,164,255,.30)');
    g.addColorStop(0.45, 'rgba(140,134,230,.08)');
    g.addColorStop(1, 'rgba(120,110,220,0)');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, LW, LH);

    // Soft luminous disk band underneath the streaks.
    ctx.save();
    ctx.translate(cx, cy);
    ctx.rotate(tilt);
    ctx.scale(1, flat);
    g = ctx.createRadialGradient(0, 0, R * 1.2, 0, 0, R * 3.9);
    g.addColorStop(0, 'rgba(225,222,255,.55)');
    g.addColorStop(0.25, 'rgba(200,196,255,.22)');
    g.addColorStop(1, 'rgba(160,150,255,0)');
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.arc(0, 0, R * 3.9, 0, Math.PI * 2);
    ctx.fill();
    ctx.restore();

    // Wispy outflow toward the upper right (as in the reference).
    ctx.lineCap = 'round';
    for (let i = 0; i < 9; i++) {
      const k = i / 8;
      const wob = Math.sin(t * 0.0006 + i) * 2;
      const a0 = 0.07 + 0.06 * (1 - k);
      const lg = ctx.createLinearGradient(cx, cy, LW, 0);
      lg.addColorStop(0, `rgba(215,210,255,${a0})`);
      lg.addColorStop(0.6, `rgba(205,200,255,${a0 * 0.8})`);
      lg.addColorStop(1, 'rgba(200,196,255,0)');
      ctx.strokeStyle = lg;
      ctx.lineWidth = 0.6 + (1 - k) * 1.4;
      ctx.beginPath();
      ctx.moveTo(cx + R * 0.9, cy - R * 0.4);
      ctx.quadraticCurveTo(cx + 34 + k * 10, cy - 30 - k * 8 + wob, LW - 4, 6 + k * 12 + wob);
      ctx.stroke();
    }

    // Back half of the accretion disk.
    for (const p of parts) orbit(ctx, p, false);

    // Gravitationally lensed image of the far disk, arching over the hole.
    ctx.save();
    ctx.translate(cx, cy);
    ctx.rotate(tilt);
    g = ctx.createLinearGradient(-R * 1.6, 0, R * 1.6, 0);
    g.addColorStop(0, 'rgba(240,238,255,.85)');
    g.addColorStop(0.5, 'rgba(210,206,255,.45)');
    g.addColorStop(1, 'rgba(240,238,255,.7)');
    ctx.strokeStyle = g;
    ctx.lineWidth = 2.4;
    ctx.shadowColor = 'rgba(200,196,255,.9)';
    ctx.shadowBlur = 8;
    ctx.beginPath();
    ctx.ellipse(0, 0, R * 1.42, R * 1.22, 0, Math.PI * 1.02, Math.PI * 1.98);
    ctx.stroke();
    ctx.restore();
    ctx.restore();

    // Event horizon + photon ring.
    ctx.save();
    ctx.shadowColor = 'rgba(225,222,255,.95)';
    ctx.shadowBlur = 10;
    ctx.fillStyle = '#000';
    ctx.beginPath();
    ctx.arc(cx, cy, R, 0, Math.PI * 2);
    ctx.fill();
    ctx.shadowBlur = 6;
    ctx.strokeStyle = 'rgba(245,244,255,.9)';
    ctx.lineWidth = 1.1;
    ctx.beginPath();
    ctx.arc(cx, cy, R + 0.6, 0, Math.PI * 2);
    ctx.stroke();
    ctx.restore();
    ctx.fillStyle = '#000';
    ctx.beginPath();
    ctx.arc(cx, cy, R - 0.4, 0, Math.PI * 2);
    ctx.fill();

    // Front half of the disk passes in front of the hole.
    ctx.save();
    ctx.globalCompositeOperation = 'lighter';
    g = ctx.createRadialGradient(cx, cy, R, cx, cy, R * 3.8);
    g.addColorStop(0, 'rgba(235,233,255,.5)');
    g.addColorStop(1, 'rgba(235,233,255,0)');
    ctx.strokeStyle = g;
    ctx.lineWidth = 3;
    ctx.beginPath();
    ctx.ellipse(cx, cy, R * 1.55, R * 1.55 * flat, tilt, 0, Math.PI);
    ctx.stroke();
    for (const p of parts) orbit(ctx, p, true);
    ctx.restore();

    if (!reduce) for (const p of parts) p.a += p.w * dt * 0.0016;
  }

  let last = performance.now();
  let lastStars = 0;
  function frame(t) {
    const dt = Math.min(64, t - last);
    last = t;
    if (!document.hidden) {
      drawLogo(t, dt);
      if (t - lastStars > 66) { drawStars(reduce ? 0 : t); lastStars = t; }
    }
    requestAnimationFrame(frame);
  }
  drawStars(0);
  requestAnimationFrame(frame);
})();
