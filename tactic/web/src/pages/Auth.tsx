import { useState } from 'react';
import { Link, useLocation } from 'wouter';
import { post } from '../lib/api';
import { useSession } from '../lib/store';
import type { Me } from '../lib/store';

export default function Auth({ mode }: { mode: 'login' | 'register' }) {
  const [, go] = useLocation();
  const setUser = useSession((s) => s.setUser);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const submit = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.currentTarget)) as Record<string, string>;
    setBusy(true);
    setError(null);
    try {
      setUser(await post<Me>(`/api/auth/${mode}`, f));
      const next = sessionStorage.getItem('tactic.next');
      sessionStorage.removeItem('tactic.next');
      go(next ?? '/', { replace: true });
    } catch (x) { setError((x as Error).message); setBusy(false); }
  };
  const reg = mode === 'register';
  return (
    <div className="page auth">
      <form className="panel" onSubmit={submit} key={mode}>
        <h1>{reg ? 'Create your account' : 'Sign in'}</h1>
        {reg ? <>
          <label>Username<input name="username" autoComplete="username" required minLength={3} maxLength={20} pattern="[A-Za-z0-9_\-]+" title="Letters, digits, - and _" autoFocus /></label>
          <label>Email<input name="email" type="email" autoComplete="email" required /></label>
        </> : <label>Username or email<input name="login" autoComplete="username" required autoFocus /></label>}
        <label>Password<input name="password" type="password" autoComplete={reg ? 'new-password' : 'current-password'} required minLength={reg ? 8 : 1} /></label>
        {reg && <small className="muted">At least 8 characters.</small>}
        {error && <p className="form-error" role="alert">{error}</p>}
        <button className="btn primary big wide" disabled={busy}>{busy ? 'One moment…' : reg ? 'Create account' : 'Sign in'}</button>
        <p className="muted center">{reg ? <>Already have an account? <Link href="/login">Sign in</Link></> : <>New here? <Link href="/register">Create an account</Link></>}</p>
      </form>
    </div>
  );
}
