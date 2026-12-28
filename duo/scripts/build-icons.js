'use strict';
// Renders the DUO mark to the PNG and ICO files in assets/. Only needed when
// the logo changes; the results are committed. Requires Playwright's Chromium.
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

const out = path.join(__dirname, '..', 'assets');
// Two halves of one circle, shifted along the seam that joins them.
const mark = (a, b) => `<path fill="${a}" d="M15 3.5v19a9.5 9.5 0 0 1 0-19Z"/><path fill="${b}" d="M17 9.5v19a9.5 9.5 0 0 0 0-19Z"/>`;
const tile = (r) => `<rect width="32" height="32" rx="${r}" fill="#101713"/><rect x=".25" y=".25" width="31.5" height="31.5" rx="${r - 0.25}" fill="none" stroke="#24352B" stroke-width=".5"/>`;
const svg = (body, box = '0 0 32 32') => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${box}">${body}</svg>`;
const app = svg(`${tile(7)}<g transform="translate(16 16) scale(.8) translate(-16 -16)">${mark('#12A875', '#087A50')}</g>`);
// Small sizes drop the tile's border and use the space for the mark.
const small = svg(`<rect width="32" height="32" rx="6" fill="#101713"/>${mark('#17B983', '#0B8F5F')}`);

function ico(images) {
  const head = Buffer.alloc(6 + 16 * images.length);
  head.writeUInt16LE(1, 2);
  head.writeUInt16LE(images.length, 4);
  let offset = head.length;
  images.forEach(({ size, png }, i) => {
    const e = 6 + 16 * i;
    head[e] = head[e + 1] = size === 256 ? 0 : size;
    head.writeUInt16LE(1, e + 4);
    head.writeUInt16LE(32, e + 6);
    head.writeUInt32LE(png.length, e + 8);
    head.writeUInt32LE(offset, e + 12);
    offset += png.length;
  });
  return Buffer.concat([head, ...images.map((i) => i.png)]);
}

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  const render = async (source, size) => {
    await page.setViewportSize({ width: size, height: size });
    await page.setContent(`<style>*{margin:0}svg{display:block;width:${size}px;height:${size}px}</style>${source}`);
    return page.screenshot({ omitBackground: true });
  };
  const images = [];
  for (const size of [16, 24, 32, 48, 64, 128, 256]) images.push({ size, png: await render(size < 48 ? small : app, size) });
  fs.writeFileSync(path.join(out, 'icon.ico'), ico(images));
  fs.writeFileSync(path.join(out, 'icon.png'), await render(app, 256));
  const tray = { 'tray-off': ['#A9B4AD', '#77837C'], 'tray-on': ['#17B983', '#0B8F5F'] };
  for (const [name, [a, b]] of Object.entries(tray)) {
    const source = svg(mark(a, b), '3 3 26 26');
    fs.writeFileSync(path.join(out, `${name}.png`), await render(source, 16));
    fs.writeFileSync(path.join(out, `${name}@1.5x.png`), await render(source, 24));
    fs.writeFileSync(path.join(out, `${name}@2x.png`), await render(source, 32));
  }
  fs.writeFileSync(path.join(out, 'logo.svg'), svg(mark('#12A875', '#087A50')));
  fs.writeFileSync(path.join(out, 'logo-mono.svg'), svg(mark('currentColor', 'currentColor')));
  await browser.close();
})();
