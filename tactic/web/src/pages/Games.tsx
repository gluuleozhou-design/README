import { FileInput } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link } from 'wouter';
import { CATEGORIES } from '@tactic/shared/timeControls';
import { GameRow } from '../components/GameRow';
import { Empty, Loading, Page, Panel, Segmented, SignInGate } from '../components/ui';
import { get } from '../lib/api';
import { fail, useSession } from '../lib/store';
import type { GameRecord } from '../lib/types';
import { Import } from './Analysis';

export default function Games() {
  const user = useSession((s) => s.user);
  const [mode, setMode] = useState('');
  const [category, setCategory] = useState('');
  const [result, setResult] = useState('');
  const [opening, setOpening] = useState('');
  const [games, setGames] = useState<GameRecord[] | null>(null);
  const [more, setMore] = useState(false);
  const [importing, setImporting] = useState(false);
  const [version, setVersion] = useState(0);
  const load = async (before?: string) => {
    const q = new URLSearchParams(Object.entries({ mode, category, result, opening: opening.trim(), before: before ?? '', limit: '25' }).filter(([, v]) => v));
    return get<{ games: GameRecord[]; more: boolean }>(`/api/games?${q}`);
  };
  useEffect(() => {
    if (!user) return;
    let live = true;
    const t = setTimeout(() => load().then((r) => { if (live) { setGames(r.games); setMore(r.more); } }, fail), opening ? 250 : 0);
    return () => { live = false; clearTimeout(t); };
  }, [user?.id, mode, category, result, opening, version]);
  if (!user) return <Page title="Game history"><SignInGate what="see your games" /></Page>;
  const any = mode || category || result || opening;
  return (
    <Page title="Game history" actions={<button className="btn" onClick={() => setImporting(true)}><FileInput size={16} /> Import PGN</button>}>
      <div className="filters">
        <Segmented label="Result" value={result} onChange={setResult} options={[{ id: '', name: 'All' }, { id: 'win', name: 'Won' }, { id: 'draw', name: 'Drawn' }, { id: 'loss', name: 'Lost' }]} />
        <label>Type<select value={mode} onChange={(e) => setMode(e.target.value)}><option value="">All</option><option value="ranked">Ranked</option><option value="casual">Casual</option><option value="bot">Bots</option><option value="import">Imported</option></select></label>
        <label>Time control<select value={category} onChange={(e) => setCategory(e.target.value)}><option value="">All</option>{CATEGORIES.map((c) => <option key={c}>{c}</option>)}</select></label>
        <label>Opening<input type="search" value={opening} onChange={(e) => setOpening(e.target.value)} placeholder="Any" /></label>
      </div>
      {!games ? <Loading /> : games.length ? <Panel><div className="rows">{games.map((g) => <GameRow key={g.id} g={g} full onDeleted={() => setVersion(version + 1)} />)}</div>{more && <button className="btn wide" onClick={() => load(games.at(-1)!.createdAt).then((r) => { setGames([...games, ...r.games]); setMore(r.more); }, fail)}>Show more</button>}</Panel>
        : <Empty title={any ? 'No games match' : 'No games yet'} action={!any && <Link className="btn primary" href="/play">Play a game</Link>}>{any ? 'Change the filters to see more.' : 'Finished games are kept here with their reviews.'}</Empty>}
      {importing && <Import close={() => setImporting(false)} signedIn use={(t) => { sessionStorage.setItem('tactic.analysis', JSON.stringify(t)); location.assign('/analysis'); }} />}
    </Page>
  );
}
