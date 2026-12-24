import { Crown } from 'lucide-react';
import { Component, lazy, Suspense, useEffect } from 'react';
import type { ReactNode } from 'react';
import { Link, Route, Switch, useLocation } from 'wouter';
import { AnalysisIcon, BookIcon, GearIcon, HomeIcon, LearnIcon, PlayIcon, PuzzleIcon, StatsIcon } from './components/Icons';
import { Avatar, Loading, Problem, Toasts } from './components/ui';
import { useLive } from './lib/live';
import { useApi, useSession } from './lib/store';
import Home from './pages/Home';

const Play = lazy(() => import('./pages/Play'));
const Bots = lazy(() => import('./pages/Bots'));
const Challenge = lazy(() => import('./pages/Challenge'));
const Review = lazy(() => import('./pages/Review'));
const Analysis = lazy(() => import('./pages/Analysis'));
const Puzzles = lazy(() => import('./pages/Puzzles'));
const Practice = lazy(() => import('./pages/Practice'));
const Learn = lazy(() => import('./pages/Learn'));
const Openings = lazy(() => import('./pages/Openings'));
const Statistics = lazy(() => import('./pages/Statistics'));
const Games = lazy(() => import('./pages/Games'));
const Profile = lazy(() => import('./pages/Profile'));
const Leaderboard = lazy(() => import('./pages/Leaderboard'));
const Settings = lazy(() => import('./pages/Settings'));
const Premium = lazy(() => import('./pages/Premium'));
const Auth = lazy(() => import('./pages/Auth'));

export type Ratings = Record<string, { rating: number; provisional: boolean; games: number; wins: number; losses: number; draws: number }>;

const NAV = [
  ['/', 'Home', HomeIcon], ['/play', 'Play', PlayIcon], ['/puzzles', 'Puzzles', PuzzleIcon], ['/analysis', 'Analysis', AnalysisIcon], ['/learn', 'Learn', LearnIcon],
  ['/openings', 'Opening Explorer', BookIcon], ['/statistics', 'Statistics', StatsIcon], ['/settings', 'Settings', GearIcon],
] as const;
/** Pages that live under another entry in the sidebar. */
const PARENT: Record<string, string> = { '/bots': '/play', '/join': '/play', '/review': '/analysis', '/practice': '/learn', '/games': '/statistics', '/leaderboard': '/statistics' };

function Sidebar() {
  const [path] = useLocation();
  const user = useSession((s) => s.user);
  const playing = useLive((s) => !!s.game && !s.game.end);
  const { data: ratings, reload } = useApi<Ratings>(user ? '/api/ratings' : null);
  const rated = useLive((s) => s.rated);
  useEffect(() => { if (rated) reload(); }, [rated, reload]);
  const root = `/${path.split('/')[1]}`;
  const active = PARENT[root] ?? root;
  const best = ratings && Object.entries(ratings).filter(([k, r]) => k !== 'puzzle' && r.games).sort((a, b) => b[1].games - a[1].games)[0];
  return (
    <nav className="sidebar" aria-label="Main">
      <Link href="/" className="brand"><i className="logo" /><span>TACTIC</span></Link>
      <ul>{NAV.map(([href, name, Icon]) => (
        <li key={href}><Link href={href} className={active === href ? 'on' : ''} aria-current={active === href ? 'page' : undefined} title={name}><Icon size={22} /><span>{name}</span>{href === '/play' && playing && <em>Live</em>}</Link></li>
      ))}</ul>
      <div className="side-foot">
        {user ? (
          <Link href={`/player/${user.username}`} className="side-user"><Avatar user={{ id: user.id, name: user.username, rev: user.avatarRev }} size={38} /><span><b>{user.username}</b><small>{best ? `${best[1].rating}${best[1].provisional ? '?' : ''} ${best[0]}` : 'Unrated'}</small></span></Link>
        ) : <Link href="/login" className="side-user"><Avatar user={{ name: 'Guest' }} size={38} /><span><b>Guest</b><small>Sign in to save progress</small></span></Link>}
        <Link href="/premium" className="side-premium"><Crown size={20} fill="currentColor" /><span><b>Premium</b><small>{user?.plan === 'premium' ? 'You are a member' : 'Unlock more features'}</small></span></Link>
      </div>
    </nav>
  );
}

class Boundary extends Component<{ children: ReactNode; path: string }, { error: Error | null }> {
  state = { error: null as Error | null };
  static getDerivedStateFromError(error: Error) { return { error }; }
  componentDidUpdate(prev: { path: string }) { if (prev.path !== this.props.path && this.state.error) this.setState({ error: null }); }
  render() { return this.state.error ? <div className="page"><Problem text={this.state.error.message} retry={() => location.reload()} /></div> : this.props.children; }
}

export function App() {
  const { load, ready, user, offline } = useSession();
  const [path] = useLocation();
  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    if (user) useLive.getState().connect();
    else useLive.getState().disconnect();
  }, [user?.id]);
  useEffect(() => { document.querySelector('main')?.scrollTo(0, 0); }, [path]);
  return (
    <div className="app">
      <Sidebar />
      <main className={path === '/' ? 'home' : ''}>
        {offline && <div className="banner">The TACTIC server is not reachable. Bots and analysis still work; everything else needs the server.</div>}
        {!ready ? <Loading /> : (
          <Boundary path={path}><Suspense fallback={<Loading />}>
            <Switch>
              <Route path="/" component={Home} />
              <Route path="/play" component={Play} />
              <Route path="/bots" component={Bots} />
              <Route path="/join/:code">{(p) => <Challenge code={p.code} />}</Route>
              <Route path="/review/:id">{(p) => <Review key={p.id} id={p.id} />}</Route>
              <Route path="/analysis" component={Analysis} />
              <Route path="/puzzles" component={Puzzles} />
              <Route path="/practice" component={Practice} />
              <Route path="/learn" component={Learn} />
              <Route path="/openings" component={Openings} />
              <Route path="/statistics" component={Statistics} />
              <Route path="/games" component={Games} />
              <Route path="/player/:name">{(p) => <Profile key={p.name} name={p.name} />}</Route>
              <Route path="/leaderboard" component={Leaderboard} />
              <Route path="/settings" component={Settings} />
              <Route path="/premium" component={Premium} />
              <Route path="/login">{() => <Auth mode="login" />}</Route>
              <Route path="/register">{() => <Auth mode="register" />}</Route>
              <Route><div className="page"><div className="empty"><h3>There is nothing here</h3><Link className="btn" href="/">Back to home</Link></div></div></Route>
            </Switch>
          </Suspense></Boundary>
        )}
      </main>
      <Toasts />
    </div>
  );
}
