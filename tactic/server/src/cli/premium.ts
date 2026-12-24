/** Usage: npm run premium -w server -- <username> [days|off] */
import { loadConfig } from '../config.ts';
import { openDb } from '../db.ts';
import { setPlan } from '../routes/premium.ts';

const [, , name, arg] = process.argv;
if (!name) throw new Error('Usage: npm run premium -w server -- <username> [days|off]');
const c = loadConfig();
const db = await openDb(c.databaseUrl, c.dataDir);
const until = arg === 'off' ? 'off' : arg ? new Date(Date.now() + Number(arg) * 86400000) : null;
const rows = await setPlan(db, 'username_key', name.toLowerCase(), until);
console.log(rows.length ? `${rows[0].username}: ${until === 'off' ? 'free' : `premium${until ? ` until ${until.toISOString().slice(0, 10)}` : ''}`}` : 'No such user.');
await db.close();
