import { existsSync } from 'node:fs';
import type { IncomingMessage } from 'node:http';
import { fileURLToPath } from 'node:url';
import cookie from '@fastify/cookie';
import rateLimit from '@fastify/rate-limit';
import serveStatic from '@fastify/static';
import Fastify from 'fastify';
import type { FastifyInstance } from 'fastify';
import { WebSocketServer } from 'ws';
import { authRoutes, tokenFromCookieHeader, userForToken } from './auth.ts';
import type { Config } from './config.ts';
import type { Db } from './db.ts';
import { FairPlayWorker } from './fairplay.ts';
import { Hub } from './hub.ts';
import { gameRoutes } from './routes/games.ts';
import { learnRoutes } from './routes/learn.ts';
import { premiumRoutes } from './routes/premium.ts';
import { puzzleRoutes } from './routes/puzzles.ts';
import { userRoutes } from './routes/users.ts';

declare module 'fastify' { interface FastifyRequest { rawBody?: Buffer } }

export interface App { http: FastifyInstance; hub: Hub; close(): Promise<void> }

export async function buildApp(db: Db, config: Config): Promise<App> {
  const app = Fastify({ bodyLimit: 256 * 1024, trustProxy: config.production, logger: false });
  await app.register(cookie);
  // Counts API calls only, per account, or per address for visitors. Otherwise a school or office
  // behind one address would run out by loading pages.
  await app.register(rateLimit, { max: 600, timeWindow: '1 minute', allowList: (req) => !req.url.startsWith('/api/'), keyGenerator: (req) => (req.user ? `user:${req.user.id}` : req.ip) });

  // Same-origin only: SameSite cookies plus an Origin check on anything that changes state.
  const sameOrigin = (origin: string | undefined, host: string | undefined) => {
    if (!origin) return true;
    if (config.origin) return origin === config.origin;
    try {
      const o = new URL(origin);
      return o.host === host || (!config.production && ['localhost', '127.0.0.1'].includes(o.hostname));
    } catch { return false; }
  };
  const baseUrl = (h: { host?: string }) => config.origin ?? `${config.production ? 'https' : 'http'}://${h.host}`;

  app.decorateRequest('user', null);
  app.addHook('onRequest', async (req, reply) => {
    // Cross-origin isolation gives the browser SharedArrayBuffer, which multi-threaded Stockfish needs.
    reply.header('Cross-Origin-Opener-Policy', 'same-origin').header('Cross-Origin-Embedder-Policy', 'require-corp').header('Cross-Origin-Resource-Policy', 'same-origin')
      .header('X-Content-Type-Options', 'nosniff').header('Referrer-Policy', 'same-origin').header('X-Frame-Options', 'DENY')
      .header('Content-Security-Policy', "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; worker-src 'self' blob:; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self' ws: wss:; frame-ancestors 'none'; base-uri 'self'; form-action 'self'");
    if (!req.url.startsWith('/api/')) return;
    reply.header('Cache-Control', 'no-store');
    if (req.method !== 'GET' && !req.url.startsWith('/api/premium/webhook') && !sameOrigin(req.headers.origin, req.headers.host)) return reply.code(403).send({ error: 'Cross-site request refused.' });
    req.user = await userForToken(db, req.cookies.tactic_session);
  });
  app.removeContentTypeParser('application/json');
  app.addContentTypeParser('application/json', { parseAs: 'buffer' }, (req, body, done) => {
    if ((req.routeOptions.config as { rawBody?: boolean }).rawBody) req.rawBody = body as Buffer;
    try { done(null, body.length ? JSON.parse(String(body)) : {}); } catch { done(Object.assign(new Error('Invalid JSON.'), { statusCode: 400 }), undefined); }
  });
  app.addContentTypeParser(/^image\//, { parseAs: 'buffer', bodyLimit: 200_000 }, (_req, body, done) => done(null, body));
  app.setErrorHandler((err: Error & { statusCode?: number; validation?: { message?: string; instancePath?: string }[] }, req, reply) => {
    if (err.validation) return reply.code(400).send({ error: `Check the ${err.validation[0]?.instancePath?.replace(/^\//, '') || 'request'}: ${err.validation[0]?.message ?? 'invalid value'}.` });
    if (err.statusCode === 429) return reply.code(429).send({ error: 'Too many requests. Wait a minute and try again.' });
    if (err.statusCode && err.statusCode < 500) return reply.code(err.statusCode).send({ error: err.message });
    console.error(`${req.method} ${req.url} failed:`, err);
    return reply.code(500).send({ error: 'Something went wrong on the server.' });
  });

  const hub = new Hub(db, config);
  const fair = config.fairPlay ? new FairPlayWorker(db) : null;
  if (fair) hub.onRankedEnd = () => fair.poke();

  authRoutes(app, db, config.production);
  userRoutes(app, db, () => hub.counts);
  gameRoutes(app, db);
  puzzleRoutes(app, db);
  learnRoutes(app, db);
  premiumRoutes(app, db, config, baseUrl);

  const dist = fileURLToPath(new URL('../../web/dist/', import.meta.url));
  const hasWeb = existsSync(`${dist}index.html`);
  if (hasWeb) await app.register(serveStatic, { root: dist, wildcard: false, setHeaders: (res, path) => { if (/\/(assets|engine)\//.test(path)) void res.header('Cache-Control', 'public, max-age=31536000, immutable'); } });
  app.setNotFoundHandler((req, reply) => {
    if (req.url.startsWith('/api/') || !hasWeb || req.method !== 'GET' || /\.\w+$/.test(req.url.split('?')[0])) return reply.code(404).send({ error: 'Not found.' });
    return reply.type('text/html').sendFile('index.html');
  });

  const wss = new WebSocketServer({ noServer: true, maxPayload: 32 * 1024 });
  app.server.on('upgrade', (req: IncomingMessage, socket, head) => {
    const refuse = (code: string) => socket.end(`HTTP/1.1 ${code}\r\nConnection: close\r\n\r\n`);
    if (req.url?.split('?')[0] !== '/ws') return refuse('404 Not Found');
    if (!sameOrigin(req.headers.origin, req.headers.host)) return refuse('403 Forbidden');
    userForToken(db, tokenFromCookieHeader(req.headers.cookie)).then((user) => {
      if (!user) return refuse('401 Unauthorized');
      wss.handleUpgrade(req, socket, head, (ws) => hub.connect(ws, user));
    }).catch(() => refuse('500 Internal Server Error'));
  });

  await hub.restore();
  fair?.poke();
  return {
    http: app, hub,
    close: async () => { fair?.stop(); await hub.close(); wss.close(); await app.close(); await db.close(); },
  };
}
