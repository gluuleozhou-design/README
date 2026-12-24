import { useEffect } from 'react';
import { Link, useLocation } from 'wouter';
import { Empty, Loading, SignInGate } from '../components/ui';
import { useLive } from '../lib/live';
import { useSession } from '../lib/store';

export default function Challenge({ code }: { code: string }) {
  const user = useSession((s) => s.user);
  const { status, game, challengeError } = useLive();
  const [, go] = useLocation();
  useEffect(() => {
    if (!user) sessionStorage.setItem('tactic.next', `/join/${code}`);
    if (status === 'online' && (!game || game.end)) { useLive.setState({ challengeError: null }); useLive.getState().leave(); useLive.getState().send({ t: 'challenge-accept', code }); }
  }, [status, code, user]);
  useEffect(() => { if (game && !game.end) go('/play', { replace: true }); }, [game?.id, game?.end]);
  return <div className="page">{!user ? <SignInGate what="accept this invitation" /> : challengeError ? <Empty title="This invitation cannot be used" action={<Link className="btn" href="/play">Go to Play</Link>}>{challengeError}</Empty> : <Loading label="Joining the game" />}</div>;
}
