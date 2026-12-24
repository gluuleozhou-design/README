import { Bot, CheckCircle2, Dumbbell, GraduationCap, Lock, Minus, Puzzle, BookOpen, SearchCheck, TrendingDown, TrendingUp, Sparkles } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'wouter';
import { MIN_GAMES } from '@tactic/shared/insights';
import type { LearningProfile, Metric, PlanTask, Weakness } from '@tactic/shared/insights';
import { CATEGORIES } from '@tactic/shared/timeControls';
import { LineChart, Meter } from '../components/Charts';
import { Empty, Loading, Page, Panel, Problem, Segmented, SignInGate } from '../components/ui';
import { useApi, useSession } from '../lib/store';

type Learn = Omit<LearningProfile, 'plan'> & { plan: (PlanTask & { done: number })[]; lockedTasks: number; due: number; unreviewed: number; history: { category: string; rating: number; at: string }[] };
const ICON = { puzzles: Puzzle, practice: Dumbbell, bot: Bot, opening: BookOpen, review: SearchCheck };
const link = (t: PlanTask) => t.kind === 'puzzles' ? `/puzzles?theme=${t.theme}` : t.kind === 'practice' ? '/practice' : t.kind === 'bot' ? `/bots?style=${t.personality}` : t.kind === 'opening' ? `/openings?find=${encodeURIComponent(t.opening)}` : t.gameIds[0] ? `/review/${t.gameIds[0]}` : '/games';

export default function LearnPage() {
  const user = useSession((s) => s.user);
  const { data, error, reload } = useApi<Learn>(user ? '/api/learn' : null);
  if (!user) return <Page title="Learn"><SignInGate what="get a training plan" /></Page>;
  if (error) return <Page title="Learn"><Problem text={error} retry={reload} /></Page>;
  if (!data) return <Loading />;
  const ready = data.games >= MIN_GAMES;
  return (
    <Page title="Learn" lead={data.games ? `Based on ${data.games} reviewed game${data.games === 1 ? '' : 's'} and ${data.moves.toLocaleString()} of your moves` : 'Your games decide what you work on'}
      actions={<>{data.due > 0 && <Link className="btn primary" href="/practice"><Dumbbell size={16} /> Practise {data.due} mistake{data.due === 1 ? '' : 's'}</Link>}{data.unreviewed > 0 && <Link className="btn" href="/games">{data.unreviewed} unreviewed</Link>}</>}>
      {!ready && (
        <div className="notice"><GraduationCap size={26} /><div><b>{data.games ? `${MIN_GAMES - data.games} more reviewed game${MIN_GAMES - data.games === 1 ? '' : 's'} to go` : 'Review three games to start'}</b><p>Patterns only mean something across several games. {data.unreviewed ? `You have ${data.unreviewed} finished game${data.unreviewed === 1 ? '' : 's'} waiting.` : 'Play a bot or import games you have already played.'}</p></div><Link className="btn primary" href={data.unreviewed ? '/games' : '/bots'}>{data.unreviewed ? 'Choose a game' : 'Play a bot'}</Link></div>
      )}
      <div className="learn">
        <Panel title="This week’s plan" className="plan">
          {data.plan.length ? <ol>{data.plan.map((t) => { const I = ICON[t.kind]; const done = t.done >= t.target; return <li key={t.id} className={done ? 'done' : ''}><Link href={link(t)}>{done ? <CheckCircle2 size={22} /> : <I size={22} />}<div><b>{t.title}</b><small>{t.why}</small>{t.kind !== 'review' && <div className="task-progress"><Meter value={t.done} max={t.target} /><small>{t.done}/{t.target}</small></div>}</div></Link></li>; })}</ol> : <p className="muted">Your plan appears once there are games to learn from.</p>}
          {data.lockedTasks > 0 && <Link className="locked" href="/premium"><Lock size={16} /> {data.lockedTasks} more task{data.lockedTasks === 1 ? '' : 's'} with Premium</Link>}
        </Panel>
        <Panel title="What costs you games">
          {data.weaknesses.length ? <ul className="weak">{data.weaknesses.map((w) => <WeakRow key={w.id} w={w} />)}</ul> : <p className="muted">{ready ? 'No pattern stands out. Keep reviewing.' : 'Recurring problems appear here with the moves that show them.'}</p>}
        </Panel>
        <Panel title="Your numbers" className="span2"><div className="metrics">{data.metrics.map((m) => <MetricTile key={m.key} m={m} />)}</div></Panel>
        {data.strengths.length > 0 && <Panel title="What you do well"><ul className="strong">{data.strengths.map((s) => <li key={s.id}><Sparkles size={18} /><div><b>{s.title}</b><small>{s.detail}</small></div></li>)}</ul></Panel>}
        <Panel title="Rating over time" className={data.strengths.length ? '' : 'span2'}><RatingChart history={data.history} /></Panel>
      </div>
    </Page>
  );
}

const TREND = { improving: [TrendingUp, 'Improving'], steady: [Minus, 'Steady'], worse: [TrendingDown, 'Getting worse'], new: [Minus, 'New'] } as const;
function WeakRow({ w }: { w: Weakness }) {
  const [I, label] = TREND[w.trend];
  return <li><div className="weak-head"><b>{w.title}</b><span className={`trend ${w.trend}`}><I size={14} />{label}</span></div><p>{w.detail}</p>{w.evidence.length > 0 && <div className="chips small">{w.evidence.slice(0, 5).map((e) => <Link key={`${e.gameId}${e.ply}`} href={`/review/${e.gameId}?ply=${e.ply}`} title="Open this moment">{Math.floor(e.ply / 2) + 1}{e.ply % 2 ? '…' : '.'} {e.san}</Link>)}{w.theme && <Link className="go" href={`/puzzles?theme=${w.theme}`}>Train it</Link>}</div>}</li>;
}
/** Counts, not scores out of 100, so they get no bar and a rise is bad news. */
const LOWER_IS_BETTER = ['blunders', 'missedPerGame', 'acpl'];
function MetricTile({ m }: { m: Metric }) {
  const step = m.key === 'blunders' || m.key === 'missedPerGame' ? 10 : 1;
  const d = m.value != null && m.previous != null ? Math.round((m.value - m.previous) * step) / step : 0;
  const count = LOWER_IS_BETTER.includes(m.key);
  const shown = (v: number) => (count && m.key !== 'acpl' ? v.toFixed(1) : Math.round(v));
  return <div className="metric" title={m.help}><span>{m.label}</span><strong>{m.value == null ? '–' : shown(m.value)}{d !== 0 && <small className={d > 0 !== count ? 'up' : 'down'}>{d > 0 ? '+' : ''}{d}</small>}</strong>{!count && <Meter value={m.value ?? 0} />}<small>{m.value == null ? 'Not enough data yet' : m.help}</small></div>;
}
export function RatingChart({ history }: { history: { category: string; rating: number; at: string }[] }) {
  const cats = [...CATEGORIES, 'puzzle'].filter((c) => history.some((h) => h.category === c));
  const [cat, setCat] = useState<string | null>(null);
  if (!cats.length) return <Empty title="No rated games yet" action={<Link className="btn" href="/play">Play ranked</Link>}>Your rating line starts with your first ranked game.</Empty>;
  const cur = cat && cats.includes(cat as never) ? cat : [...cats].sort((a, b) => history.filter((h) => h.category === b).length - history.filter((h) => h.category === a).length)[0];
  const pts = history.filter((h) => h.category === cur).map((h, i) => ({ x: i, y: h.rating, label: new Date(h.at).toLocaleDateString(undefined, { month: 'short', day: 'numeric' }) }));
  return <>{cats.length > 1 && <Segmented label="Rating" value={cur} onChange={setCat} options={cats.map((c) => ({ id: c, name: c }))} />}<LineChart points={pts} /></>;
}
