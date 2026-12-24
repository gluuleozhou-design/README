import { useState } from 'react';
import { Link } from 'wouter';
import { MiniBoard } from '../components/Board';
import { EngineSettings, ROW } from '../components/EngineSettings';
import { Page, Panel, Segmented, Toggle } from '../components/ui';
import { post } from '../lib/api';
import { useLive } from '../lib/live';
import { toast, useSession } from '../lib/store';
import type { AnalysisMode, Settings as S } from '../lib/store';
import { START_FEN } from '@tactic/shared/san';

export default function Settings() {
  const { settings: s, patch, user } = useSession();
  const sw = (k: { [K in keyof S]: S[K] extends boolean ? K : never }[keyof S], name: string, help?: string) => <ROW name={name} help={help}><Toggle label={name} on={s[k]} onChange={(v) => patch({ [k]: v })} /></ROW>;
  return (
    <Page title="Settings" lead={user ? 'Saved to your account' : 'Saved on this device'}>
      <div className="grid2">
        <Panel title="Board">
          <div className="board-pick" role="radiogroup" aria-label="Board colours">{(['royal', 'ice', 'slate'] as const).map((t) => <button key={t} role="radio" aria-checked={s.boardTheme === t} className={s.boardTheme === t ? 'on' : ''} onClick={() => patch({ boardTheme: t })}><div className={`swatch theme-${t}`}><i /><i /><i /><i /></div>{t[0].toUpperCase() + t.slice(1)}</button>)}<div className="preview"><MiniBoard fen={START_FEN} /></div></div>
          {sw('coordinates', 'Coordinates')}{sw('showLegal', 'Show legal moves')}{sw('animations', 'Animate pieces')}{sw('sound', 'Sounds')}{sw('background3d', '3D pieces on the home screen', 'Turn off to save battery')}
        </Panel>
        <Panel title="Playing">
          {sw('premoves', 'Premoves', 'Queue a move while your opponent is thinking')}{sw('autoQueen', 'Always promote to a queen')}{sw('confirmResign', 'Confirm before resigning')}
          {sw('directConnections', 'Direct connections between players', 'Faster, but you and your opponent can see each other’s IP address. Used only if both players turn it on. Otherwise moves go through a relay or the server.')}
        </Panel>
        <Panel title="Live analysis"><EngineSettings /></Panel>
        <Panel title="Game review">
          <ROW name="Depth" help="You can change this for a single game while reviewing"><Segmented<AnalysisMode> label="Review depth" value={s.reviewMode} onChange={(v) => patch({ reviewMode: v })} options={[{ id: 'quick', name: 'Quick' }, { id: 'deep', name: 'Deep' }, { id: 'maximum', name: 'Maximum' }]} /></ROW>
          {sw('autoReview', 'Start reviews automatically', 'Begin as soon as a finished game is opened')}
        </Panel>
        <Panel title="Account" className="span2">{user ? <Password email={user.email} /> : <p><Link href="/login">Sign in</Link> or <Link href="/register">create an account</Link> to keep your settings, games and training on every device.</p>}</Panel>
      </div>
    </Page>
  );
}

function Password({ email }: { email: string }) {
  const [error, setError] = useState<string | null>(null);
  const submit = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = e.currentTarget;
    setError(null);
    try {
      await post('/api/me/password', Object.fromEntries(new FormData(form)));
      form.reset();
      useLive.getState().disconnect();
      useLive.getState().connect();
      toast('Password changed. Other devices were signed out.', 'good');
    } catch (x) { setError((x as Error).message); }
  };
  return <form className="inline-form" onSubmit={submit}><p>Signed in as {email}</p><input type="text" autoComplete="username" value={email} readOnly hidden /><label>Current password<input name="current" type="password" autoComplete="current-password" required /></label><label>New password<input name="next" type="password" autoComplete="new-password" minLength={8} required /></label><button className="btn">Change password</button>{error && <p className="form-error" role="alert">{error}</p>}</form>;
}
