import { createHash, randomBytes, randomInt, scrypt as scryptCb, timingSafeEqual } from 'node:crypto';
import type { FastifyInstance, FastifyReply, FastifyRequest } from 'fastify';
import type { Db } from './db.ts';

const N = 2 ** 16;
const R = 8;
const P = 1;
const KEY = 32;
const scrypt = (pw: string, salt: Buffer, n = N, r = R, p = P) =>
  new Promise<Buffer>((ok, no) => scryptCb(pw.normalize('NFKC'), salt, KEY, { N: n, r, p, maxmem: 256 * n * r }, (e, k) => (e ? no(e) : ok(k))));

export async function hashPassword(pw: string): Promise<string> {
  const salt = randomBytes(16);
  return `scrypt$${N}$${R}$${P}$${salt.toString('base64')}$${(await scrypt(pw, salt)).toString('base64')}`;
}
export async function verifyPassword(pw: string, stored: string): Promise<boolean> {
  const [, n, r, p, salt, key] = stored.split('$');
  const want = Buffer.from(key, 'base64');
  return timingSafeEqual(want, await scrypt(pw, Buffer.from(salt, 'base64'), Number(n), Number(r), Number(p)));
}

const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789';
export const newId = (len = 12) => Array.from({ length: len }, () => ALPHABET[randomInt(ALPHABET.length)]).join('');

export interface User { id: string; username: string; email: string; plan: 'free' | 'premium'; settings: Record<string, unknown>; bio: string; avatar_rev: number; created_at: Date }
declare module 'fastify' { interface FastifyRequest { user: User | null } }

const COOKIE = 'tactic_session';
const DAYS = 30;
const hashToken = (t: string) => createHash('sha256').update(t).digest('hex');

export async function userForToken(db: Db, token: string | undefined): Promise<User | null> {
  if (!token) return null;
  const [u] = await db.q(
    `SELECT u.id, u.username, u.email, u.settings, u.bio, u.avatar_rev, u.created_at,
            CASE WHEN u.plan = 'premium' AND (u.plan_until IS NULL OR u.plan_until > now()) THEN 'premium' ELSE 'free' END AS plan
       FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = $1 AND s.expires_at > now()`, [hashToken(token)]);
  return (u as User) ?? null;
}
export const tokenFromCookieHeader = (h: string | undefined) => h?.split(/;\s*/).find((c) => c.startsWith(`${COOKIE}=`))?.slice(COOKIE.length + 1);

export function requireUser(req: FastifyRequest, reply: FastifyReply): User | null {
  if (!req.user) reply.code(401).send({ error: 'Sign in to do this.' });
  return req.user;
}

export function authRoutes(app: FastifyInstance, db: Db, production: boolean) {
  const start = async (reply: FastifyReply, userId: string) => {
    const token = randomBytes(32).toString('base64url');
    await db.q(`INSERT INTO sessions (token_hash, user_id, expires_at) VALUES ($1, $2, now() + interval '${DAYS} days')`, [hashToken(token), userId]);
    reply.setCookie(COOKIE, token, { httpOnly: true, sameSite: 'lax', secure: production, path: '/', maxAge: DAYS * 86400 });
  };
  const me = (u: User) => ({ id: u.id, username: u.username, email: u.email, plan: u.plan, settings: u.settings, bio: u.bio, avatarRev: u.avatar_rev, createdAt: u.created_at });
  const limited = { rateLimit: { max: 12, timeWindow: '1 minute' } };
  // Verifying against a throwaway hash keeps response time the same for unknown accounts.
  const decoy = hashPassword(randomBytes(12).toString('hex'));

  app.post<{ Body: { username: string; email: string; password: string } }>('/api/auth/register', {
    config: limited,
    schema: { body: { type: 'object', required: ['username', 'email', 'password'], additionalProperties: false, properties: {
      username: { type: 'string', pattern: '^[A-Za-z0-9_-]{3,20}$' }, email: { type: 'string', maxLength: 254, pattern: '^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$' }, password: { type: 'string', minLength: 8, maxLength: 200 } } } },
  }, async (req, reply) => {
    const { username, password } = req.body;
    const email = req.body.email.toLowerCase();
    const [clash] = await db.q('SELECT username_key = $1 AS name FROM users WHERE username_key = $1 OR email = $2 LIMIT 1', [username.toLowerCase(), email]);
    if (clash) return reply.code(409).send({ error: clash.name ? 'That username is taken.' : 'An account with this email already exists.' });
    const id = newId();
    const made = await db.q('INSERT INTO users (id, username, username_key, email, password) VALUES ($1,$2,$3,$4,$5) ON CONFLICT DO NOTHING RETURNING id', [id, username, username.toLowerCase(), email, await hashPassword(password)]);
    if (!made.length) return reply.code(409).send({ error: 'That username or email is taken.' });
    await start(reply, id);
    const [u] = await db.q('SELECT * FROM users WHERE id = $1', [id]);
    return me(u as User);
  });

  app.post<{ Body: { login: string; password: string } }>('/api/auth/login', {
    config: limited,
    schema: { body: { type: 'object', required: ['login', 'password'], additionalProperties: false, properties: { login: { type: 'string', maxLength: 254 }, password: { type: 'string', maxLength: 200 } } } },
  }, async (req, reply) => {
    const key = req.body.login.toLowerCase();
    const [u] = await db.q('SELECT id, password FROM users WHERE username_key = $1 OR email = $1', [key]);
    const ok = await verifyPassword(req.body.password, u?.password ?? (await decoy));
    if (!u || !ok) return reply.code(401).send({ error: 'Wrong username or password.' });
    await start(reply, u.id);
    await db.q('DELETE FROM sessions WHERE expires_at < now()');
    const [full] = await db.q(`SELECT *, CASE WHEN plan='premium' AND (plan_until IS NULL OR plan_until > now()) THEN 'premium' ELSE 'free' END AS plan FROM users WHERE id = $1`, [u.id]);
    return me(full as User);
  });

  app.post('/api/auth/logout', async (req, reply) => {
    const t = req.cookies[COOKIE];
    if (t) await db.q('DELETE FROM sessions WHERE token_hash = $1', [hashToken(t)]);
    reply.clearCookie(COOKIE, { path: '/' });
    return { ok: true };
  });

  app.get('/api/me', async (req) => ({ user: req.user ? me(req.user) : null }));

  app.post<{ Body: { current: string; next: string } }>('/api/me/password', {
    config: limited,
    schema: { body: { type: 'object', required: ['current', 'next'], additionalProperties: false, properties: { current: { type: 'string', maxLength: 200 }, next: { type: 'string', minLength: 8, maxLength: 200 } } } },
  }, async (req, reply) => {
    const u = requireUser(req, reply);
    if (!u) return reply;
    const [row] = await db.q('SELECT password FROM users WHERE id = $1', [u.id]);
    if (!(await verifyPassword(req.body.current, row.password))) return reply.code(403).send({ error: 'Your current password is not correct.' });
    await db.q('UPDATE users SET password = $2 WHERE id = $1', [u.id, await hashPassword(req.body.next)]);
    // Sign out everywhere else.
    await db.q('DELETE FROM sessions WHERE user_id = $1', [u.id]);
    await start(reply, u.id);
    return { ok: true };
  });
}
