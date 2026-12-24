import { useState } from 'react';
import { Link } from 'wouter';
import { CATEGORIES } from '@tactic/shared/timeControls';
import { Avatar, Empty, Loading, Page, Panel, Segmented } from '../components/ui';
import { useApi, useSession } from '../lib/store';

export default function Leaderboard() {
  const [cat, setCat] = useState<string>('blitz');
  const me = useSession((s) => s.user?.id);
  const { data } = useApi<{ start: number; placement: number; players: { rank: number; id: string; username: string; avatarRev: number; rating: number; games: number; wins: number; losses: number; draws: number }[] }>(`/api/leaderboard?category=${cat}`);
  return (
    <Page title="Leaderboards" actions={<Segmented label="Time control" value={cat} onChange={setCat} options={CATEGORIES.map((c) => ({ id: c, name: c }))} />}>
      {!data ? <Loading /> : data.players.length ? <Panel><table className="board-table"><thead><tr><th>#</th><th>Player</th><th>Rating</th><th>Games</th><th>Won / drawn / lost</th></tr></thead><tbody>{data.players.map((p) => <tr key={p.id} className={p.id === me ? 'me' : ''}><td>{p.rank}</td><td><Link href={`/player/${p.username}`}><Avatar user={{ id: p.id, name: p.username, rev: p.avatarRev }} size={28} />{p.username}</Link></td><td><b>{p.rating}</b></td><td>{p.games}</td><td>{p.wins} / {p.draws} / {p.losses}</td></tr>)}</tbody></table></Panel>
        : <Empty title={`Nobody is ranked in ${cat} yet`} action={<Link className="btn primary" href="/play">Play ranked</Link>}>{`Players appear after ${data.placement} placement games, once their rating has settled.`}</Empty>}
    </Page>
  );
}
