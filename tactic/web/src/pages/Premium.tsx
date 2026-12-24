import { Bot, Check, Crown, FileText, Library, ListChecks } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link } from 'wouter';
import { BOT_LEVELS } from '@tactic/shared/bots';
import { post } from '../lib/api';
import { fail, useApi, useSession } from '../lib/store';

const PERKS = [
  [ListChecks, 'The complete training plan', 'Every task your games suggest, not only the first three.'],
  [FileText, 'Performance reports', 'A written report on your results, weaknesses and openings that you can download.'],
  [Library, 'Unlimited repertoires', 'Build as many as you need. The free plan includes two.'],
  [Bot, 'Bots at any rating', `Set an exact target between ${BOT_LEVELS[0].elo} and ${BOT_LEVELS[6].elo}.`],
] as const;
const FREE = ['Unlimited games against people and bots', 'Full game reviews at every depth, with explanations', 'Analysis board with Stockfish', 'All puzzles and the daily tactic', 'Practice from your own mistakes', 'Opening explorer and statistics'];

export default function Premium() {
  const { user, load } = useSession();
  const { data } = useApi<{ available: boolean; price: { amount: number | null; currency: string; interval: string } | null; active: boolean }>('/api/premium');
  const [busy, setBusy] = useState(false);
  const active = user?.plan === 'premium';
  // Stripe confirms the payment to the server; look again until it has.
  useEffect(() => {
    if (!new URLSearchParams(location.search).has('done') || active) return;
    const t = setInterval(() => void load(), 2000);
    return () => clearInterval(t);
  }, [active]);
  const open = async (path: string) => { setBusy(true); try { location.assign((await post<{ url: string }>(path)).url); } catch (e) { fail(e); setBusy(false); } };
  const price = data?.price?.amount != null ? new Intl.NumberFormat(undefined, { style: 'currency', currency: data.price.currency }).format(data.price.amount / 100) : null;
  return (
    <div className="page premium">
      <section className="premium-hero"><Crown size={40} /><h1>TACTIC Premium</h1><p>More structure for people who train seriously.</p>
        {active ? <><b className="member"><Check size={18} /> You are a member</b>{data?.available && <button className="btn" disabled={busy} onClick={() => void open('/api/premium/portal')}>Manage subscription</button>}</>
          : !data ? null : !data.available ? <p className="muted">Payments are not set up on this server yet, so memberships cannot be bought here.</p>
          : !user ? <Link className="btn primary big" href="/register">Create an account first</Link>
          : <button className="btn primary big" disabled={busy} onClick={() => void open('/api/premium/checkout')}>{price ? `Join for ${price} per ${data.price!.interval}` : 'Join Premium'}</button>}
      </section>
      <div className="perks">{PERKS.map(([I, t, d]) => <div className="panel" key={t}><I size={26} /><h3>{t}</h3><p>{d}</p></div>)}</div>
      <section className="panel"><header><h2>Always free</h2></header><ul className="checks">{FREE.map((f) => <li key={f}><Check size={17} />{f}</li>)}</ul></section>
    </div>
  );
}
