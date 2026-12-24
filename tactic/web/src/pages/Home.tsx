import { ChevronRight, Zap } from 'lucide-react';
import { lazy, Suspense } from 'react';
import { Link, useLocation } from 'wouter';
import type { Ratings } from '../App';
import { MiniBoard } from '../components/Board';
import { GameRow } from '../components/GameRow';
import { AnalysisIcon, LearnIcon, PuzzleIcon, SwordsIcon } from '../components/Icons';
import { useLive } from '../lib/live';
import { useApi, useSession } from '../lib/store';
import type { GameRecord } from '../lib/types';

const HeroScene = lazy(() => import('../components/HeroScene'));

const CARDS = [
  ['/play', SwordsIcon, 'Play', 'Battle online or against a bot'],
  ['/puzzles', PuzzleIcon, 'Puzzles', 'Train your tactics'],
  ['/analysis', AnalysisIcon, 'Analysis', 'Review your games'],
  ['/learn', LearnIcon, 'Learn', 'Improve your chess'],
] as const;

export default function Home() {
  const user = useSession((s) => s.user);
  const [, go] = useLocation();
  const { data: ratings } = useApi<Ratings>(user ? '/api/ratings' : null);
  const { data: games } = useApi<{ games: GameRecord[] }>(user ? '/api/games?limit=4' : null);
  const { data: daily } = useApi<{ fen: string; rating: number; moves: number; done: boolean; solved: boolean | null }>('/api/puzzles/daily');
  const main = ratings && (Object.entries(ratings).filter(([k, r]) => k !== 'puzzle' && r.games).sort((a, b) => b[1].games - a[1].games)[0] ?? ['blitz', ratings.blitz]);
  const last = games?.games.find((g) => g.mode === 'ranked' && g.category === main?.[0]);
  const diff = last ? (last.you === 'w' ? last.white.diff : last.black.diff) : null;

  const quick = () => {
    if (!user) return go('/bots');
    go('/play');
    if (!useLive.getState().game || useLive.getState().game!.end) useLive.getState().findGame('5+0', 'ranked', false);
  };
  return (
    <>
      <section className="hero">
        <Suspense fallback={null}><HeroScene /></Suspense>
        <div className="hero-body">
          <div className="hero-title"><h1>TACTIC</h1><p>Precision above all</p></div>
          <div className="hero-cards">{CARDS.map(([href, Icon, name, text]) => <Link key={href} href={href}><Icon size={52} /><b>{name}</b><span>{text}</span></Link>)}</div>
        </div>
        <div className="hero-foot">
          <div className="quick"><Zap size={34} fill="currentColor" /><div><b>Quick Match</b><span>{user ? 'Ranked 5+0 blitz against someone near your rating' : 'Play a bot now, no account needed'}</span></div><button className="btn primary big" onClick={quick}>Play Now <ChevronRight size={18} /></button></div>
          <Link href={user ? '/statistics' : '/register'} className="your-rating">
            <img src="/pieces/wK.svg" alt="" />
            {main && main[1] ? <div><span>Your {main[0]} rating</span><b>{main[1].rating}{main[1].provisional && <small title="Provisional until your placement games are done">?</small>}{!!diff && <i className={diff > 0 ? 'up' : 'down'} title={`${diff > 0 ? '+' : ''}${diff} in your last game`} />}</b></div> : <div><span>Your rating</span><b className="small">Create account</b></div>}
          </Link>
        </div>
      </section>
      <section className="home-more">
        <div className="panel">
          <header><h2>Recent games</h2>{!!games?.games.length && <Link href="/games">All games</Link>}</header>
          {games?.games.length ? <div className="rows">{games.games.map((g) => <GameRow key={g.id} g={g} />)}</div>
            : <div className="empty small"><p>{user ? 'Your finished games show up here, ready to review.' : 'Sign in to keep your games and reviews.'}</p><Link className="btn" href={user ? '/bots' : '/login'}>{user ? 'Play a bot' : 'Sign in'}</Link></div>}
        </div>
        <div className="panel daily">
          <header><h2>Daily tactic</h2>{daily && <span className="muted">Rated {daily.rating}</span>}</header>
          {daily && <div className="daily-body"><MiniBoard fen={daily.fen} orientation={daily.fen.split(' ')[1] as 'w' | 'b'} /><div><p><b>{daily.fen.split(' ')[1] === 'w' ? 'White' : 'Black'} to move.</b> Find the best {daily.moves === 1 ? 'move' : `${daily.moves} moves`}.</p>{daily.done && <p className="muted">{daily.solved ? 'Solved today. Come back tomorrow.' : 'Attempted today. You can still replay it.'}</p>}<Link className="btn primary" href="/puzzles?daily=1">{daily.done ? 'Replay' : 'Solve it'}</Link></div></div>}
        </div>
      </section>
    </>
  );
}
