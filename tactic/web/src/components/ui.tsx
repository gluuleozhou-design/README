import { useEffect, useRef } from 'react';
import type { ReactNode } from 'react';
import { X } from 'lucide-react';
import { Link } from 'wouter';
import { describeScore, formatScore, winPercent } from '@tactic/shared/evaluation';
import type { Color, Score } from '@tactic/shared/types';
import { useSession, useSetting } from '../lib/store';

export function Page({ title, lead, actions, children, className = '' }: { title: string; lead?: string; actions?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <div className={`page ${className}`}>
      <header className="page-head"><div><h1>{title}</h1>{lead && <p>{lead}</p>}</div>{actions && <div className="actions">{actions}</div>}</header>
      {children}
    </div>
  );
}
export const Panel = ({ title, aside, children, className = '' }: { title?: string; aside?: ReactNode; children: ReactNode; className?: string }) => (
  <section className={`panel ${className}`}>{(title || aside) && <header>{title && <h2>{title}</h2>}{aside}</header>}{children}</section>
);
export const Empty = ({ title, children, action }: { title: string; children?: ReactNode; action?: ReactNode }) => (
  <div className="empty"><h3>{title}</h3>{children && <p>{children}</p>}{action}</div>
);
export const Loading = ({ label = 'Loading' }: { label?: string }) => <div className="loading" role="status"><i />{label}</div>;
export const Problem = ({ text, retry }: { text: string; retry?: () => void }) => <div className="empty"><h3>This did not load</h3><p>{text}</p>{retry && <button className="btn" onClick={retry}>Try again</button>}</div>;

export function Segmented<T extends string>({ value, options, onChange, label }: { value: T; options: { id: T; name: ReactNode; title?: string }[]; onChange: (v: T) => void; label: string }) {
  return <div className="segmented" role="radiogroup" aria-label={label}>{options.map((o) => <button key={o.id} role="radio" aria-checked={value === o.id} className={value === o.id ? 'on' : ''} title={o.title} onClick={() => onChange(o.id)}>{o.name}</button>)}</div>;
}
export const Toggle = ({ on, onChange, label }: { on: boolean; onChange: (v: boolean) => void; label: string }) => (
  <button className={`toggle ${on ? 'on' : ''}`} role="switch" aria-checked={on} aria-label={label} onClick={() => onChange(!on)}><i /></button>
);

export function Modal({ title, onClose, children, wide }: { title: string; onClose: () => void; children: ReactNode; wide?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => { ref.current?.showModal(); }, []);
  return (
    <dialog ref={ref} className={`modal ${wide ? 'wide' : ''}`} onClose={onClose} onCancel={onClose} onMouseDown={(e) => { if (e.target === ref.current) onClose(); }}>
      <div><header><h2>{title}</h2><button className="icon-btn" aria-label="Close" onClick={onClose}><X size={18} /></button></header>{children}</div>
    </dialog>
  );
}

export function EvalBar({ score, orientation, turn }: { score: Score | null; orientation: Color; turn?: Color }) {
  const view = useSetting('evalView');
  const white = score ? winPercent(score, 'w') : 50;
  const bottom = orientation === 'w' ? white : 100 - white;
  const text = score ? formatScore(score, view === 'turn' && turn ? turn : 'w') : '–';
  const bottomAhead = bottom >= 50;
  return (
    <div className={`evalbar ${orientation}`} title={score ? describeScore(score) : 'No evaluation yet'} role="meter" aria-label="Evaluation" aria-valuenow={Math.round(white)} aria-valuemin={0} aria-valuemax={100} aria-valuetext={score ? `${text}. ${describeScore(score)}` : 'No evaluation yet'}>
      <div style={{ transform: `scaleY(${bottom / 100})` }} />
      <span className={bottomAhead ? 'low' : 'high'}>{text.replace(/^[+-]/, '')}</span>
    </div>
  );
}

export function Avatar({ user, size = 40 }: { user: { id?: string | null; name: string; rev?: number; bot?: boolean }; size?: number }) {
  if (user.id && user.rev) return <img className="avatar" src={`/api/users/${user.id}/avatar?v=${user.rev}`} width={size} height={size} alt="" />;
  // Stable piece per name, so players without a picture are still easy to tell apart.
  const n = [...user.name].reduce((h, c) => (h * 31 + c.charCodeAt(0)) >>> 0, 7);
  return <span className="avatar" style={{ width: size, height: size, backgroundImage: `url(/pieces/${user.bot ? 'b' : 'w'}${'KQRBN'[n % 5]}.svg)` }} />;
}

export function Toasts() {
  const toasts = useSession((s) => s.toasts);
  return <div className="toasts" role="status" aria-live="polite">{toasts.map((t) => <div key={t.id} className={t.tone}>{t.text}</div>)}</div>;
}
export const SignInGate = ({ what }: { what: string }) => (
  <Empty title={`Sign in to ${what}`} action={<div className="row center"><Link className="btn primary" href="/register">Create account</Link><Link className="btn" href="/login">Sign in</Link></div>}>
    Your games, reviews and training are stored with your account.
  </Empty>
);
export const ago = (d: string | Date) => {
  const s = (Date.now() - new Date(d).getTime()) / 1000;
  if (s < 90) return 'just now';
  if (s < 5400) return `${Math.round(s / 60)} min ago`;
  if (s < 86400 * 1.5) return `${Math.round(s / 3600)} h ago`;
  if (s < 86400 * 30) return `${Math.round(s / 86400)} days ago`;
  return new Date(d).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });
};
export const clockText = (ms: number) => {
  const s = Math.max(0, ms) / 1000;
  if (s < 20) return `0:${s.toFixed(1).padStart(4, '0')}`;
  const t = Math.ceil(s);
  return t >= 3600 ? `${Math.floor(t / 3600)}:${String(Math.floor(t / 60) % 60).padStart(2, '0')}:${String(t % 60).padStart(2, '0')}` : `${Math.floor(t / 60)}:${String(t % 60).padStart(2, '0')}`;
};
