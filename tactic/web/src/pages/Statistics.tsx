import { FileDown, Trophy } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'wouter';
import type { EndReason } from '@tactic/shared/game';
import { REASON_TEXT } from '@tactic/shared/game';
import { CATEGORIES } from '@tactic/shared/timeControls';
import { LineChart, ResultBar, Stat } from '../components/Charts';
import { Empty, Loading, Page, Panel, Problem, SignInGate } from '../components/ui';
import { useApi, useSession } from '../lib/store';
import { RatingChart } from './Learn';

interface Tally { games: number; wins: number; draws: number; losses: number }
interface Stats {
  total: number; wins: number; draws: number; losses: number; reviewed: number; winRate: number | null; accuracy: number | null; acpl: number | null; durationSec: number | null; blundersPerGame: number | null; tacticsFound: number | null; tacticalChances: number;
  bestWin: { gameId: string; opponent: string; rating: number } | null; bestAccuracy: { gameId: string; accuracy: number } | null;
  byColor: Record<string, Tally>; byCategory: Record<string, Tally>; byReason: Record<string, Tally>; openings: { name: string; games: number; wins: number; draws: number }[]; accuracySeries: { gameId: string; at: string; accuracy: number }[]; ratings: { category: string; rating: number; at: string }[];
}
const EMPTY = { category: '', days: '', opponent: '', opening: '', mode: '' };

export default function Statistics() {
  const user = useSession((s) => s.user);
  const [f, setF] = useState(EMPTY);
  const qs = new URLSearchParams(Object.entries(f).filter(([, v]) => v)).toString();
  const { data: s, error, reload } = useApi<Stats>(user ? `/api/stats?${qs}` : null);
  const { data: base } = useApi<Stats>(user ? '/api/stats?' : null);
  if (!user) return <Page title="Statistics"><SignInGate what="see your statistics" /></Page>;
  const pick = (k: keyof typeof EMPTY, label: string, options: [string, string][]) => <label>{label}<select value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })}><option value="">All</option>{options.map(([v, n]) => <option key={v} value={v}>{n}</option>)}</select></label>;
  const n = (x: number | null, d = 0, unit = '') => (x == null ? '–' : `${x.toFixed(d)}${unit}`);
  return (
    <Page title="Statistics" className="wide" actions={<><Link className="btn" href="/games">Game history</Link><Link className="btn" href="/leaderboard"><Trophy size={16} /> Leaderboards</Link>{user.plan === 'premium' ? <a className="btn" href="/api/report" download><FileDown size={16} /> Report</a> : <Link className="btn quiet" href="/premium"><FileDown size={16} /> Report with Premium</Link>}</>}>
      <div className="filters">
        {pick('category', 'Time control', [...CATEGORIES.map((c) => [c, c] as [string, string])])}
        {pick('days', 'Period', [['7', 'Last 7 days'], ['30', 'Last 30 days'], ['90', 'Last 90 days'], ['365', 'Last year']])}
        {pick('opponent', 'Opponent', [['human', 'People'], ['bot', 'Bots'], ['import', 'Imported']])}
        {pick('mode', 'Game type', [['ranked', 'Ranked'], ['casual', 'Casual']])}
        {pick('opening', 'Opening', (base?.openings ?? []).map((o) => [o.name, o.name]))}
        {qs && <button className="btn quiet" onClick={() => setF(EMPTY)}>Clear</button>}
      </div>
      {error ? <Problem text={error} retry={reload} /> : !s ? <Loading /> : !s.total ? <Empty title={qs ? 'No games match these filters' : 'No finished games yet'} action={qs ? <button className="btn" onClick={() => setF(EMPTY)}>Clear filters</button> : <Link className="btn primary" href="/play">Play a game</Link>} /> : (
        <div className="grid2">
          <div className="tiles span2">
            <Stat label="Games" value={s.total} note={`${s.wins} won, ${s.draws} drawn, ${s.losses} lost`} /><Stat label="Win rate" value={n(s.winRate, 0, '%')} />
            <Stat label="Accuracy" value={n(s.accuracy, 1, '%')} note={`${s.reviewed} reviewed`} /><Stat label="Average centipawn loss" value={n(s.acpl)} note="Lower is better" />
            <Stat label="Blunders per game" value={n(s.blundersPerGame, 1)} /><Stat label="Tactics found" value={n(s.tacticsFound, 0, '%')} note={`${s.tacticalChances} chances`} />
            <Stat label="Average game" value={s.durationSec == null ? '–' : s.durationSec < 90 ? `${Math.round(s.durationSec)} s` : `${Math.round(s.durationSec / 60)} min`} />
          </div>
          <Panel title="Rating"><RatingChart history={s.ratings} /></Panel>
          <Panel title="Accuracy by game">{s.accuracySeries.length > 1 ? <LineChart unit="%" max={100} points={s.accuracySeries.map((a, i) => ({ x: i, y: a.accuracy, label: new Date(a.at).toLocaleDateString(undefined, { month: 'short', day: 'numeric' }) }))} /> : <p className="muted">Review at least two games to see a line here.</p>}</Panel>
          <Panel title="Results">
            <Rows rows={[['All games', s], ['As White', s.byColor.w], ['As Black', s.byColor.b], ...Object.entries(s.byCategory).map(([k, v]) => [k[0].toUpperCase() + k.slice(1), v] as [string, Tally])]} />
          </Panel>
          <Panel title="Openings">{s.openings.length ? <Rows rows={s.openings.slice(0, 9).map((o) => [o.name, { games: o.games, wins: o.wins, draws: o.draws, losses: o.games - o.wins - o.draws }])} /> : <p className="muted">No recognised openings in these games.</p>}</Panel>
          <Panel title="Best performances"><ul className="plain">{s.bestWin ? <li><Link href={`/review/${s.bestWin.gameId}`}>Strongest opponent beaten: <b>{s.bestWin.opponent}, {s.bestWin.rating}</b></Link></li> : <li className="muted">No win against a rated opponent yet.</li>}{s.bestAccuracy ? <li><Link href={`/review/${s.bestAccuracy.gameId}`}>Most accurate game: <b>{s.bestAccuracy.accuracy.toFixed(1)}%</b></Link></li> : <li className="muted">Review a game of 15 moves or more to set an accuracy record.</li>}</ul></Panel>
          <Panel title="How games end"><Rows rows={Object.entries(s.byReason).sort((a, b) => b[1].games - a[1].games).map(([k, v]) => [k === 'unknown' ? 'Not recorded' : REASON_TEXT[k as EndReason] ?? k, v])} /></Panel>
        </div>
      )}
    </Page>
  );
}
const Rows = ({ rows }: { rows: [string, { games?: number; total?: number; wins: number; draws: number; losses: number } | undefined][] }) => <table className="results"><thead><tr><th /><th>Games</th><th>Won, drawn, lost</th></tr></thead><tbody>{rows.filter((r) => r[1]).map(([name, t]) => <tr key={name}><th scope="row">{name}</th><td>{t!.games ?? t!.total}</td><td><ResultBar w={t!.wins} d={t!.draws} b={t!.losses} /></td></tr>)}</tbody></table>;
