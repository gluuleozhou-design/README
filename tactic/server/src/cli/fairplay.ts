/** Lists players whose ranked games deserve a human look. Usage: npm run fairplay -w server */
import { loadConfig } from '../config.ts';
import { openDb } from '../db.ts';

const c = loadConfig();
const db = await openDb(c.databaseUrl, c.dataDir);
const rows = await db.q(`SELECT u.username, count(*)::int AS games, round(avg(f.score)::numeric, 0) AS score, round((avg(f.top1) * 100)::numeric, 0) AS top1, round(avg(f.acpl)::numeric, 1) AS acpl, round(avg(f.time_cv)::numeric, 2) AS time_cv,
   (SELECT count(*)::int FROM fairplay_events e WHERE e.user_id = u.id AND e.kind = 'illegal-move') AS illegal
   FROM fairplay_reports f JOIN users u ON u.id = f.user_id GROUP BY u.id, u.username HAVING count(*) >= 5 AND avg(f.score) >= 55 ORDER BY avg(f.score) DESC LIMIT 50`);
console.log(rows.length ? 'Evidence, not a verdict. Look at the games before acting.' : 'Nobody stands out (needs at least five checked games).');
if (rows.length) console.table(rows);
await db.close();
