import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';

export type Row = Record<string, any>;
export interface Queryable { q<T extends Row = Row>(sql: string, params?: unknown[]): Promise<T[]> }
export interface Db extends Queryable {
  tx<T>(fn: (t: Queryable) => Promise<T>): Promise<T>;
  close(): Promise<void>;
  kind: 'postgres' | 'embedded';
}

/**
 * PostgreSQL when a URL is given. Without one, the embedded build of PostgreSQL
 * (PGlite) runs in-process, so development needs no database server. Both speak
 * the same SQL; production should always use a real server.
 */
export async function openDb(url: string | null, dataDir: string | null): Promise<Db> {
  const db = url ? await openPostgres(url) : await openEmbedded(dataDir);
  await migrate(db);
  return db;
}

async function openPostgres(url: string): Promise<Db> {
  const { default: pg } = await import('pg');
  const pool = new pg.Pool({ connectionString: url, max: 12 });
  pool.on('error', (e) => console.error('Idle database connection failed:', e.message));
  return {
    kind: 'postgres',
    q: async (sql, params) => (await pool.query(sql, params as any[])).rows,
    tx: async (fn) => {
      const c = await pool.connect();
      try {
        await c.query('BEGIN');
        const out = await fn({ q: async (sql, params) => (await c.query(sql, params as any[])).rows });
        await c.query('COMMIT');
        return out;
      } catch (e) {
        await c.query('ROLLBACK').catch(() => undefined);
        throw e;
      } finally {
        c.release();
      }
    },
    close: () => pool.end(),
  };
}

/** Two processes writing the same embedded database would corrupt it, and PGlite does not prevent that. */
async function lock(dir: string): Promise<() => void> {
  mkdirSync(dir, { recursive: true });
  const file = `${dir}/lock`;
  const owner = existsSync(file) ? Number(readFileSync(file, 'utf8')) : 0;
  const alive = () => { try { process.kill(owner, 0); return true; } catch (e) { return (e as NodeJS.ErrnoException).code === 'EPERM'; } };
  if (owner && owner !== process.pid) {
    // After a quick restart the old server may still be closing.
    for (let i = 0; i < 25 && alive(); i++) await new Promise((r) => setTimeout(r, 200));
    if (alive()) throw new Error(`The embedded database in ${dir} is in use by process ${owner}. Stop the TACTIC server first, or delete ${file} if it is not running.`);
  }
  writeFileSync(file, String(process.pid));
  return () => rmSync(file, { force: true });
}

async function openEmbedded(dataDir: string | null): Promise<Db> {
  const { PGlite } = await import('@electric-sql/pglite');
  const unlock = dataDir ? await lock(dataDir) : () => undefined;
  const lite = await PGlite.create(dataDir ? `${dataDir}/pg` : 'memory://');
  return {
    kind: 'embedded',
    q: async (sql, params) => (await lite.query(sql, params as any[])).rows as any,
    tx: (fn) => lite.transaction((t) => fn({ q: async (sql, params) => (await t.query(sql, params as any[])).rows as any })) as any,
    close: async () => { await lite.close(); unlock(); },
  };
}

async function migrate(db: Db) {
  await db.q('CREATE TABLE IF NOT EXISTS schema_migrations (name text PRIMARY KEY, at timestamptz NOT NULL DEFAULT now())');
  const done = new Set((await db.q('SELECT name FROM schema_migrations')).map((r) => r.name));
  const dir = new URL('../migrations/', import.meta.url);
  for (const name of readdirSync(dir).filter((f) => f.endsWith('.sql')).sort()) {
    if (done.has(name)) continue;
    const sql = readFileSync(new URL(name, dir), 'utf8');
    await db.tx(async (t) => {
      for (const stmt of sql.split(/;\s*(?:\n|$)/).map((s) => s.trim()).filter(Boolean)) await t.q(stmt);
      await t.q('INSERT INTO schema_migrations (name) VALUES ($1)', [name]);
    });
  }
}
