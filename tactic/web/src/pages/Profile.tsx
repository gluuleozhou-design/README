import { Award, Camera, LogOut } from 'lucide-react';
import { useState } from 'react';
import { Link, useLocation } from 'wouter';
import type { EndReason } from '@tactic/shared/game';
import type { Color } from '@tactic/shared/types';
import type { Ratings } from '../App';
import { Meter, ResultBar, Stat } from '../components/Charts';
import { GameRow } from '../components/GameRow';
import { Avatar, Loading, Page, Panel, Problem } from '../components/ui';
import { api, post } from '../lib/api';
import { fail, toast, useApi, useSession } from '../lib/store';
import { localRecord } from '../lib/types';

interface Recent { id: string; mode: 'ranked' | 'casual' | 'bot'; category: string | null; base: number | null; inc: number | null; result: string; reason: EndReason; opening: string | null; white_name: string; black_name: string; white_rating: number | null; black_rating: number | null; created_at: string; plies: number; side: Color }
interface Data { id: string; username: string; bio: string; avatarRev: number; createdAt: string; mine: boolean; ratings: Ratings; stats: { total: number; wins: number; draws: number; losses: number; winRate: number | null; accuracy: number | null }; openings: { name: string; games: number; wins: number; draws: number }[]; recent: Recent[]; achievements: { id: string; title: string; detail: string; value: number; target: number; earned: boolean }[] }

/** Crops to a square and shrinks in the browser, so only a small picture is uploaded. */
async function shrink(file: File): Promise<Blob> {
  const img = await createImageBitmap(file);
  const s = Math.min(img.width, img.height);
  const c = Object.assign(document.createElement('canvas'), { width: 256, height: 256 });
  c.getContext('2d')!.drawImage(img, (img.width - s) / 2, (img.height - s) / 2, s, s, 0, 0, 256, 256);
  return new Promise((ok, no) => c.toBlob((b) => (b ? ok(b) : no(new Error('This picture could not be read.'))), 'image/jpeg', 0.88));
}

export default function Profile({ name }: { name: string }) {
  const { data: p, error, reload } = useApi<Data>(`/api/users/${encodeURIComponent(name)}`);
  const { user, setUser } = useSession();
  const [bio, setBio] = useState<string | null>(null);
  const [, go] = useLocation();
  if (error) return <Page title={name}><Problem text={error} retry={reload} /></Page>;
  if (!p) return <Loading />;
  const setRev = (r: { avatarRev: number }) => { if (user) setUser({ ...user, avatarRev: r.avatarRev }); reload(); };
  const upload = async (f?: File) => { if (f) try { setRev(await api('PUT', '/api/me/avatar', await shrink(f))); toast('Picture updated.', 'good'); } catch (e) { fail(e instanceof DOMException ? new Error('This picture could not be read.') : e); } };
  const earned = p.achievements.filter((a) => a.earned).length;
  return (
    <div className="page">
      <header className="profile-head panel">
        <div className="pic"><Avatar user={{ id: p.id, name: p.username, rev: p.avatarRev }} size={96} />{p.mine && <label title="Change picture"><Camera size={16} /><input type="file" accept="image/*" hidden onChange={(e) => void upload(e.target.files?.[0])} /></label>}</div>
        <div><h1>{p.username}</h1><small className="muted">Member since {new Date(p.createdAt).toLocaleDateString(undefined, { month: 'long', year: 'numeric' })}</small>
          {bio !== null ? <form onSubmit={(e) => { e.preventDefault(); api('PATCH', '/api/me', { bio }).then(() => { setBio(null); reload(); }, fail); }}><textarea maxLength={280} rows={2} value={bio} onChange={(e) => setBio(e.target.value)} aria-label="About you" autoFocus /><div className="row"><button className="btn primary">Save</button><button type="button" className="btn" onClick={() => setBio(null)}>Cancel</button></div></form> : p.bio ? <p>{p.bio}</p> : null}</div>
        {p.mine && <div className="row">{bio === null && <button className="btn" onClick={() => setBio(p.bio)}>Edit bio</button>}{p.avatarRev > 0 && <button className="btn quiet" onClick={() => api('DELETE', '/api/me/avatar').then(setRev, fail)}>Remove picture</button>}<button className="btn" onClick={() => post('/api/auth/logout').then(() => { setUser(null); go('/'); }, fail)}><LogOut size={16} /> Sign out</button></div>}
      </header>
      <div className="tiles">{Object.entries(p.ratings).map(([k, r]) => <Stat key={k} label={k} value={r.games ? `${r.rating}${r.provisional ? '?' : ''}` : '–'} note={r.games ? `${r.games} ${k === 'puzzle' ? 'puzzles' : 'games'}` : 'Unrated'} />)}</div>
      <div className="grid2">
        <Panel title="Results">{p.stats.total ? <><ResultBar w={p.stats.wins} d={p.stats.draws} b={p.stats.losses} /><p className="muted">{p.stats.total} game{p.stats.total === 1 ? '' : 's'}, {p.stats.winRate}% won{p.stats.accuracy != null ? `, ${p.stats.accuracy.toFixed(1)}% average accuracy` : ''}.</p></> : <p className="muted">No finished games yet.</p>}
          {p.openings.length > 0 && <><h3>Favourite openings</h3><ul className="plain">{p.openings.map((o) => <li key={o.name}>{o.name} <small className="muted">{o.games} game{o.games === 1 ? '' : 's'}, {Math.round(((o.wins + o.draws / 2) / o.games) * 100)}% score</small></li>)}</ul></>}</Panel>
        <Panel title="Achievements" aside={<span className="muted">{earned} of {p.achievements.length}</span>}><ul className="achievements">{p.achievements.map((a) => <li key={a.id} className={a.earned ? 'earned' : ''} title={a.detail}><Award size={22} /><div><b>{a.title}</b><small>{a.detail}</small>{!a.earned && a.target > 1 && <Meter value={a.value} max={a.target} />}</div></li>)}</ul></Panel>
        <Panel title="Recent games" className="span2" aside={p.mine && <Link href="/games">All games</Link>}>{p.recent.length ? <div className="rows">{p.recent.map((g) => <GameRow key={g.id} g={localRecord({ ...g, moves: [], sans: [], result: g.result as never, createdAt: g.created_at, you: g.side, mine: p.mine, white: { id: null, name: g.white_name, rating: g.white_rating, diff: null }, black: { id: null, name: g.black_name, rating: g.black_rating, diff: null } })} />)}</div> : <p className="muted">Nothing here yet.</p>}</Panel>
      </div>
    </div>
  );
}
