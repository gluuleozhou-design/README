import { buildApp } from './app.ts';
import { loadConfig } from './config.ts';
import { openDb } from './db.ts';

const config = loadConfig();
const db = await openDb(config.databaseUrl, config.dataDir);
if (config.production && db.kind === 'embedded') console.warn('Using the embedded database. Set DATABASE_URL to a PostgreSQL server for real deployments.');
if (!config.production && !['127.0.0.1', 'localhost', '::1'].includes(config.host)) console.warn('Listening beyond this computer without NODE_ENV=production: sign-in cookies are not limited to HTTPS.');
const app = await buildApp(db, config);
await app.http.listen({ port: config.port, host: config.host });
console.log(`TACTIC is running on http://${config.host}:${config.port} (${db.kind} database, ${config.ice.length ? `${config.ice.length} ICE server(s)` : 'no ICE servers'}, payments ${config.stripe ? 'on' : 'off'})`);

let closing = false;
for (const sig of ['SIGINT', 'SIGTERM'] as const) process.on(sig, async () => {
  if (closing) return;
  closing = true;
  await app.close().catch((e) => console.error(e));
  process.exit(0);
});
