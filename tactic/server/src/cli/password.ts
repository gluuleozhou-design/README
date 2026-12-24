/** Sets a new random password and signs the user out everywhere. Usage: npm run password -w server -- <username> */
import { hashPassword, newId } from '../auth.ts';
import { loadConfig } from '../config.ts';
import { openDb } from '../db.ts';

const name = process.argv[2];
if (!name) throw new Error('Usage: npm run password -w server -- <username>');
const c = loadConfig();
const db = await openDb(c.databaseUrl, c.dataDir);
const password = newId(14);
const [user] = await db.q('UPDATE users SET password = $2 WHERE username_key = $1 RETURNING id, username', [name.toLowerCase(), await hashPassword(password)]);
if (user) await db.q('DELETE FROM sessions WHERE user_id = $1', [user.id]);
console.log(user ? `${user.username} can sign in with: ${password}\nAsk them to change it in Settings.` : 'No such user.');
await db.close();
