/**
 * Drives the built app in a real browser: accounts, a bot game with its review,
 * a ranked game between two browsers over WebRTC, puzzles, the analysis board
 * and the opening explorer. Run `npm run build` first.
 *
 *   npm run e2e                 all flows
 *   npm run e2e -- ranked       flows whose name contains "ranked"
 *   SHOTS=dir npm run e2e       also save screenshots
 */
import { spawn } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { gunzipSync } from 'node:zlib';
import assert from 'node:assert/strict';
import { Chess } from 'chess.js';
import { spawnEngine } from '../server/src/engine/node.ts';
import { BOT_LEVELS, chooseMove } from '../shared/src/bots.ts';

const { chromium } = createRequire(import.meta.url)('playwright') as { chromium: any };
type Page = any;
const root = fileURLToPath(new URL('..', import.meta.url));
const port = 8791;
const base = `http://localhost:${port}`;
const data = mkdtempSync(join(tmpdir(), 'tactic-e2e-'));
const shots = process.env.SHOTS;
if (shots) mkdirSync(shots, { recursive: true });

const server = spawn('node', ['server/src/index.ts'], { cwd: root, env: { ...process.env, PORT: String(port), DATA_DIR: data, DATABASE_URL: '', FAIRPLAY: 'off' }, stdio: ['ignore', 'pipe', 'pipe'] });
let log = '';
server.stdout.on('data', (d) => (log += d));
server.stderr.on('data', (d) => (log += d));
const stamp = Date.now().toString(36).slice(-5);
const browser = await chromium.launch({ args: ['--use-gl=swiftshader', '--enable-webgl', '--ignore-gpu-blocklist'] });

async function open(name: string, account = true): Promise<Page> {
  const ctx = await browser.newContext({ viewport: { width: 1600, height: 960 }, deviceScaleFactor: shots ? 2 : 1 });
  await ctx.addInitScript(() => localStorage.setItem('tactic.settings', JSON.stringify({ background3d: false, sound: false, directConnections: true })));
  const p = await ctx.newPage();
  p.problems = [];
  p.on('pageerror', (e: Error) => p.problems.push(`${name}: ${e.message}`));
  p.on('console', (m: any) => { if (m.type() === 'error' && !/status of 40[149]/.test(m.text())) p.problems.push(`${name}: ${m.text()}`); });
  p.setDefaultTimeout(15_000);
  if (account) {
    await p.goto(`${base}/register`);
    await p.fill('[name=username]', `${name}_${stamp}`);
    await p.fill('[name=email]', `${name}_${stamp}@example.com`);
    await p.fill('[name=password]', 'correct horse');
    await p.click('button.primary');
    await p.waitForSelector('.hero');
    await p.evaluate(() => fetch('/api/me', { method: 'PATCH', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ settings: { directConnections: true, background3d: false, sound: false } }) }));
  }
  return p;
}
const shot = async (p: Page, name: string) => { if (shots) await p.screenshot({ path: join(shots, `${name}.png`) }); };
/** Clicks two squares the way a player would. */
async function play(p: Page, uci: string, flipped = false) {
  for (const sq of [uci.slice(0, 2), uci.slice(2, 4)]) {
    const b = await p.locator('.board:not(.mini)').boundingBox();
    const f = sq.charCodeAt(0) - 97;
    const r = Number(sq[1]) - 1;
    await p.mouse.click(b.x + ((flipped ? 7 - f : f) + 0.5) * (b.width / 8), b.y + ((flipped ? r : 7 - r) + 0.5) * (b.height / 8));
  }
  if (uci[4]) await p.click(`.promo button[aria-label*="${{ q: 'queen', r: 'rook', b: 'bishop', n: 'knight' }[uci[4]]}"]`);
}
const until = async (what: string, test: () => Promise<boolean> | boolean, ms = 15_000, every = 80) => { const end = Date.now() + ms; while (!(await test())) { if (Date.now() > end) throw new Error(`Timed out: ${what}`); await new Promise((r) => setTimeout(r, every)); } };

/** A short game between two weak bots, as a PGN with real mistakes in it. */
async function botGame(i: number): Promise<string> {
  const engine = await spawnEngine();
  const c = new Chess();
  for (const m of [['e4', 'c5'], ['d4', 'd5'], ['e4', 'e5'], ['e4', 'e6']][i]) c.move(m);
  while (!c.isGameOver() && c.history().length < 60) {
    const { uci } = await chooseMove(engine, c.fen(), { level: BOT_LEVELS[(i + c.history().length) % 2], personality: 'balanced' });
    c.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] });
  }
  engine.terminate();
  c.setHeader('White', i % 2 ? 'Rival' : 'Lena');
  c.setHeader('Black', i % 2 ? 'Lena' : 'Rival');
  c.setHeader('Result', c.isCheckmate() ? (c.turn() === 'w' ? '0-1' : '1-0') : '1/2-1/2');
  return c.pgn();
}

const flows: Record<string, () => Promise<Page[]>> = {
  async 'bot game and review'() {
    const p = await open('bot');
    await p.goto(`${base}/bots`);
    await p.click('.bot-grid button:has-text("Beginner")');
    await p.click('.segmented button:has-text("White")');
    await shot(p, 'bots');
    await p.click('text=Start game');
    const state = () => p.evaluate(() => JSON.parse(sessionStorage.getItem('tactic.botGame') ?? 'null'));
    // Good moves with one deliberate blunder, so the review has something to find.
    const plan = ['e2e4', 'g1f3', 'f1c4', 'd1e2'];
    for (let i = 0; i < 7; i++) {
      await until('bot reply', async () => (await state())?.moves.length === i * 2 || !(await p.locator('text=Hint').count()));
      const c = new Chess();
      for (const m of (await state()).moves) c.move({ from: m.slice(0, 2), to: m.slice(2, 4), promotion: m[4] });
      if (c.isGameOver()) break;
      const legal = c.moves({ verbose: true });
      const hang = i === 5 && legal.find((m) => m.piece === 'q' && c.attackers(m.to, 'b').length && !m.captured);
      const want = hang ? hang.from + hang.to : plan.find((m) => legal.some((l) => l.from + l.to === m)) ?? legal.map((m) => m.from + m.to + (m.promotion ?? ''))[Math.floor(legal.length / 2)];
      await play(p, want);
      await until('own move', async () => (await state())?.moves.length > i * 2);
      if (i === 2) { await p.reload(); await p.waitForSelector('.board'); }
    }
    await until('bot reply', async () => (await state())?.moves.length === 14 || (await p.locator('.result').count()) > 0);
    await shot(p, 'bot-game');
    if (!(await p.locator('.result').count())) await p.click('text=Resign');
    await p.click('text=Review game');
    await p.waitForURL('**/review/*');
    const t0 = Date.now();
    await p.waitForSelector('.counts');
    const first = Date.now() - t0;
    await p.click('.movelist button >> nth=2'); // browsing must work while the engine runs
    await p.waitForSelector('.movecard');
    await until('review finished', async () => /Depth \d+\+/.test(await p.locator('.coach-head').innerText()), 60_000);
    console.log(`  first review data after ${first} ms, finished after ${Date.now() - t0} ms`);
    await p.click('[aria-label="First position"]');
    await shot(p, 'review-overview');
    const moment = p.locator('.moments button');
    if (await moment.count()) {
      await moment.first().click();
      await p.waitForSelector('.movecard .lead');
      await shot(p, 'review-mistake');
      if (await p.locator('text=Try it').count()) {
        await p.click('text=Try it');
        await p.waitForSelector('.retry');
        await p.click('text=Show the answer');
        await p.waitForSelector('.line-view');
        await p.click('text=Return to the game');
      }
    }
    await until('review saved', async () => (await p.evaluate(async (id: string) => (await fetch(`/api/games/${id}/review`)).status, p.url().split('/').pop())) === 200);
    await p.reload();
    await until('saved review opens at once', async () => /Depth/.test(await p.locator('.coach-head').innerText().catch(() => '')), 4000);
    for (const [path, sel, name] of [['learn', '.learn', 'learn-new'], ['statistics', '.tiles', 'statistics-new'], ['games', '.gamerow', 'games'], ['settings', '.board-pick', 'settings'], ['premium', '.perks', 'premium'], ['practice?all=1', '.page', 'practice']]) {
      await p.goto(`${base}/${path}`);
      await p.waitForSelector(sel);
      await p.waitForTimeout(150);
      await shot(p, name);
    }
    return [p];
  },

  async 'ranked game over WebRTC'() {
    const [a, b] = await Promise.all([open('anna'), open('ben')]);
    for (const p of [a, b]) { await p.goto(`${base}/play`); await p.click('.tcs button:text-is("3+2")'); }
    await until('online', async () => (await a.locator('text=Find a 3+2 game').isEnabled()) && (await b.locator('text=Find a 3+2 game').isEnabled()));
    await a.click('text=Find a 3+2 game');
    await a.waitForSelector('.seeking');
    await shot(a, 'searching');
    await b.click('text=Find a 3+2 game');
    await Promise.all([a, b].map((p) => p.waitForSelector('.playerbar')));
    // Whoever has White's pieces at the bottom is White.
    const aWhite = (await a.locator('.coords span').first().innerText()) === 'a';
    const [w, k] = aWhite ? [a, b] : [b, a];
    await Promise.all([w, k].map((p) => p.waitForSelector('.net.peer')));
    const n = (p: Page) => p.locator('.movelist button').count();
    for (const [i, m] of ['e2e4', 'e7e5', 'd1h5', 'b8c6', 'f1c4'].entries()) {
      await until('both boards agree', async () => (await n(w)) === i && (await n(k)) === i);
      await play(i % 2 ? k : w, m, i % 2 === 1);
    }
    await until('move arrived', async () => (await n(k)) === 5);
    await shot(w, 'ranked');
    // Black drops out and returns: the game and its clock must still be there.
    await k.reload();
    await k.waitForSelector('.playerbar');
    await until('position restored', async () => (await n(k)) === 5);
    await play(k, 'g8f6', true);
    await until('reply', async () => (await n(w)) === 6);
    await play(w, 'h5f7');
    await Promise.all([w, k].map((p) => p.waitForSelector('.result')));
    assert.match(await w.locator('.result').innerText(), /You won by checkmate[\s\S]*rating: 1200/);
    assert.match(await k.locator('.result').innerText(), /You lost/);
    await shot(w, 'ranked-won');
    await k.click('.result >> text=Rematch');
    await w.click('text=Accept rematch');
    await w.waitForSelector('text=Waiting for your opponent');
    await play(k, 'd2d4');
    await until('rematch move', async () => (await n(w)) === 1);
    await play(w, 'd7d5', true);
    await until('rematch reply', async () => (await n(k)) === 2);
    await k.click('text=Offer draw');
    await w.click('.offer >> text=Accept');
    await k.waitForSelector('text=Draw by agreement');
    await w.goto(`${base}/leaderboard`);
    await w.waitForSelector('main');
    await w.waitForTimeout(300);
    await shot(w, 'leaderboard');
    await w.goto(`${base}/player/${w === a ? 'anna' : 'ben'}_${stamp}`);
    await w.waitForSelector('.tiles');
    assert.match(await w.locator('.tiles').innerText(), /2 games/);
    await shot(w, 'profile-ranked');
    return [a, b];
  },

  async 'learning from imported games'() {
    const p = await open('lena');
    const games = await Promise.all([0, 1, 2, 3].map((i) => botGame(i)));
    for (const [i, g] of games.entries()) {
      const t = Date.now();
      await p.goto(`${base}/games`);
      await p.click('text=Import PGN');
      await p.fill('textarea', g);
      await p.click('text=Save and review');
      await p.waitForURL('**/review/*');
      await p.click(`.side-pick button:text-is("${i % 2 ? 'Black' : 'White'}")`);
      await until('review saved', async () => (await p.evaluate(async (id: string) => (await fetch(`/api/games/${id}/review`)).status, p.url().split('/').pop())) === 200, 90_000, 500);
      if (process.env.TIMES) console.log(`  game ${i}: ${g.split("\n").pop()!.split(" ").length} tokens, ${Date.now() - t} ms`);
    }
    await p.goto(`${base}/learn`);
    await p.waitForSelector('text=Based on 4 reviewed games');
    await p.waitForSelector('.plan li');
    await p.waitForTimeout(200);
    await shot(p, 'learn');
    await p.goto(`${base}/statistics`);
    await p.waitForSelector('.results .resultbar');
    await p.waitForTimeout(300);
    await shot(p, 'statistics');
    // The same games must give the same numbers on both screens.
    const [learn, stats]: any = await p.evaluate(() => Promise.all(['/api/learn', '/api/stats'].map(async (u) => (await fetch(u)).json())));
    const metric = (k: string) => learn.metrics.find((m: any) => m.key === k).value;
    assert.deepEqual([metric('tactical'), metric('acpl')], [stats.tacticsFound, stats.acpl]);
    await p.goto(`${base}/player/lena_${stamp}`);
    await p.setInputFiles('input[type=file]', { name: 'me.png', mimeType: 'image/png', buffer: await p.screenshot() });
    await until('avatar saved', () => p.evaluate(async () => { const { user } = (await (await fetch('/api/me')).json()) as { user: { id: string } }; return (await fetch(`/api/users/${user.id}/avatar`)).ok; }));
    await p.goto(`${base}/player/lena_${stamp}`);
    await p.waitForSelector('.gamerow');
    await p.waitForTimeout(200);
    await shot(p, 'profile');
    await p.goto(base);
    await p.waitForSelector('.gamerow, .recent');
    await shot(p, 'home-games');
    return [p];
  },

  async 'friend challenge'() {
    const [a, b] = await Promise.all([open('cleo'), open('dan')]);
    await a.goto(`${base}/play`);
    await until('online', async () => a.locator('text=/Create a .* link/').isEnabled());
    await a.click('text=/Create a .* link/');
    const url = await a.locator('[aria-label="Invitation link"]').inputValue();
    await b.goto(url);
    await Promise.all([a, b].map((p) => p.waitForSelector('.playerbar')));
    await a.click('text=Abort');
    await b.waitForSelector('text=Game aborted');
    return [a, b];
  },

  async puzzles() {
    const p = await open('pia');
    const all = gunzipSync(readFileSync(join(root, 'server/data/puzzles.tsv.gz'))).toString().split('\n').map((l) => l.split('\t'));
    let fen = '';
    p.on('response', async (r: any) => { if (r.url().endsWith('/puzzles/next')) fen = (await r.json()).fen; });
    await p.goto(`${base}/puzzles?theme=fork`);
    await until('puzzle', () => !!fen);
    await p.waitForSelector('text=Find the strongest continuation');
    await shot(p, 'puzzle');
    const moves = all.find((x) => x[1] === fen)![2].split(' ');
    const flipped = fen.split(' ')[1] === 'w';
    const c = new Chess(fen);
    c.move({ from: moves[0].slice(0, 2), to: moves[0].slice(2, 4), promotion: moves[0][4] });
    const wrong = c.moves({ verbose: true }).find((m) => m.from + m.to !== moves[1].slice(0, 4) && !m.san.includes('#') && !m.promotion)!;
    await play(p, wrong.from + wrong.to, flipped);
    await p.waitForSelector('text=Not that one');
    await p.waitForTimeout(800);
    for (let i = 1; i < moves.length; i += 2) { await play(p, moves[i], flipped); await p.waitForTimeout(i + 2 < moves.length ? 900 : 100); }
    await p.waitForSelector('text=Next puzzle');
    assert.match(await p.locator('.verdict').innerText(), /Solved with help/);
    await shot(p, 'puzzle-solved');
    await p.click('text=Next puzzle');
    await p.waitForSelector('text=Find the strongest continuation');
    await p.click('.row >> text=Hint');
    await p.waitForSelector('text=/Theme: /');
    await p.click('text=Show solution');
    await p.waitForSelector('text=Next puzzle');
    await p.click('text=Progress');
    await p.waitForSelector('.phistory a');
    await shot(p, 'puzzle-progress');
    return [p];
  },

  async 'analysis board'() {
    const p = await open('guest', false);
    await p.goto(`${base}/analysis`);
    await until('evaluation', async () => /\d/.test(await p.locator('.pv-row').first().innerText().catch(() => '')));
    await play(p, 'e2e4');
    await play(p, 'c7c5');
    await p.waitForSelector('.opening >> text=Sicilian');
    await p.click('text=Import');
    await p.fill('dialog textarea', '[White "A"]\n[Black "B"]\n\n1. e4 e5 2. Nf3 (2. f4 exf4 (2... d5 3. exd5) 3. Nf3) 2... Nc6 3. Bb5 a6 *');
    await p.click('text=Open on the board');
    await p.waitForSelector('.tree .var');
    for (let i = 0; i < 6; i++) await p.keyboard.press('ArrowRight');
    await p.click('[aria-label="Show threats"]');
    await until('threats', async () => /would like to play/.test(await p.locator('.side-col').innerText()));
    await until('depth', async () => Number((await p.locator('.engine-head').innerText()).match(/d(\d+)/)?.[1]) >= 14);
    await shot(p, 'analysis');
    await p.click('.tools >> text=Export');
    const pgn = await p.locator('dialog textarea').inputValue();
    assert.match(pgn, /1\. e4 e5 2\. Nf3 \(2\. f4 exf4 \(2\.\.\. d5 3\. exd5\) 3\. Nf3\) 2\.\.\. Nc6 3\. Bb5 a6 \*/);
    await p.keyboard.press('Escape');
    await p.click('text=Set up');
    await p.click('text=Clear');
    await p.click('[aria-label="Place white Q"]');
    const b = await p.locator('.board').boundingBox();
    await p.mouse.click(b.x + b.width * 0.06, b.y + b.height * 0.44);
    await shot(p, 'editor');
    await p.click('text=Analyse this position');
    await until('mate found', async () => /M\d|#\d|mate/i.test(await p.locator('.pv-row').first().innerText().catch(() => '')));
    await p.keyboard.press('Control+z');
    await p.waitForSelector('.tree .var');
    return [p];
  },

  async openings() {
    const p = await open('olga');
    await p.goto(`${base}/openings`);
    await p.waitForSelector('.explorer tbody tr');
    await p.click('.explorer tbody tr >> nth=0');
    await p.waitForSelector('.optree button');
    await p.click('.explorer tbody tr >> nth=0');
    await p.waitForSelector('.engine-pick');
    await p.waitForTimeout(500);
    await shot(p, 'openings');
    await p.click('[role=tab]:has-text("Repertoire")');
    await p.fill('.new-rep input', 'White');
    await p.click('button:text-is("Create")');
    await p.click('text=Add line');
    await p.waitForSelector('text=/1 position,/');
    await p.click('text=Drill');
    await p.waitForSelector('text=Play your prepared move');
    await p.click('text=Finish');
    await p.click('[role=tab]:has-text("Find")');
    await p.waitForSelector('.suggest .resultbar');
    await shot(p, 'openings-find');
    await p.fill('[type=search]', 'najdorf');
    await p.click('.opening-hits button >> nth=0');
    await p.waitForSelector('h1:has-text("Najdorf")');
    return [p];
  },
};

let failed = 0;
for (const s of ['SIGINT', 'SIGTERM'] as const) process.on(s, () => { server.kill(); process.exit(1); });
try {
  await until('server', () => log.includes('is running on'), 20_000).catch(() => { throw new Error(`The server did not start:\n${log}`); });
  const chosen = Object.entries(flows).filter(([n]) => !process.argv[2] || n.includes(process.argv[2]));
  // Three at a time: each flow runs its own engines, and more would only wait for the processor.
  await Promise.all([0, 1, 2].map(async () => {
    for (let next = chosen.shift(); next; next = chosen.shift()) await runFlow(...next);
  }));
  async function runFlow(name: string, run: () => Promise<Page[]>) {
    const t = Date.now();
    try {
      const pages = await run();
      const problems = pages.flatMap((p) => p.problems);
      assert.deepEqual(problems, [], 'browser errors');
      console.log(`ok    ${name} (${((Date.now() - t) / 1000).toFixed(1)} s)`);
    } catch (e) {
      failed++;
      if (shots) for (const [i, p] of (await Promise.all(browser.contexts().map((c: any) => c.pages()))).flat().entries()) await p.screenshot({ path: join(shots, `fail-${i}.png`) }).catch(() => undefined);
      console.log(`FAIL  ${name}\n${(e as Error).message}\n${(e as Error).stack?.split('\n').filter((l) => l.includes('e2e.ts')).slice(0, 2).join('\n')}`); }
  }
} finally {
  await browser.close();
  server.kill();
  rmSync(data, { recursive: true, force: true });
}
process.exit(failed ? 1 : 0);
