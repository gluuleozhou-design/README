'use strict';
// Chamfered glass outlines: any element with data-cut="tl,tr,br,bl" gets an SVG
// sized to it with a gradient fill, a lit edge and a soft highlight.
(function () {
  const NS = 'http://www.w3.org/2000/svg';
  const TONES = {
    //        fill top / bottom        edge stops (top-left -> bottom-right)
    panel: { fill: ['rgba(30,29,40,.62)', 'rgba(9,9,13,.50)'], edge: ['rgba(205,203,228,.62)', 'rgba(150,147,180,.26)', 'rgba(110,107,135,.12)'] },
    field: { fill: ['rgba(26,25,35,.72)', 'rgba(9,9,13,.80)'], edge: ['rgba(190,188,215,.52)', 'rgba(150,147,178,.36)', 'rgba(175,172,205,.44)'] },
    nav: { fill: ['rgba(78,76,97,.55)', 'rgba(36,35,47,.62)'], edge: ['rgba(214,212,236,.72)', 'rgba(190,188,215,.50)', 'rgba(150,147,180,.42)'] },
  };
  let uid = 0;
  const el = (n, a) => { const e = document.createElementNS(NS, n); for (const k in a) e.setAttribute(k, a[k]); return e; };

  function draw(host) {
    const w = host.offsetWidth, h = host.offsetHeight;
    if (!w || !h) return;
    const [tl, tr, br, bl] = host.dataset.cut.split(',').map(Number);
    const tone = TONES[host.dataset.tone] || TONES.panel;
    const o = 0.6;
    const d = `M${o + tl} ${o}H${w - o - tr}L${w - o} ${o + tr}V${h - o - br}L${w - o - br} ${h - o}H${o + bl}L${o} ${h - o - bl}V${o + tl}Z`;
    let svg = host.querySelector(':scope > svg.cut');
    if (svg && svg.dataset.size === `${w}x${h}`) return;
    if (svg) svg.remove();
    const id = 'cut' + ++uid;
    svg = el('svg', { class: 'cut', viewBox: `0 0 ${w} ${h}`, width: w, height: h, 'aria-hidden': 'true' });
    svg.dataset.size = `${w}x${h}`;
    const defs = el('defs', {});
    const f = el('linearGradient', { id: id + 'f', x1: 0, y1: 0, x2: 0, y2: 1 });
    tone.fill.forEach((c, i) => f.append(el('stop', { offset: i, 'stop-color': c })));
    const e = el('linearGradient', { id: id + 'e', x1: 0, y1: 0, x2: 1, y2: 1 });
    tone.edge.forEach((c, i) => e.append(el('stop', { offset: i / 2, 'stop-color': c })));
    defs.append(f, e);
    svg.append(defs, el('path', { d, fill: `url(#${id}f)`, stroke: `url(#${id}e)`, 'stroke-width': 1.2, class: 'cut-path' }),
      el('path', { d, fill: 'none', 'stroke-width': 1.4, class: 'cut-lit' }));
    host.prepend(svg);
  }

  const ro = new ResizeObserver((list) => list.forEach((x) => draw(x.target)));
  document.querySelectorAll('[data-cut]').forEach((n) => { draw(n); ro.observe(n); });
})();
