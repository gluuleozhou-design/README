import { Bot, Download, Globe, Share2, Swords, Trash2, Trophy } from 'lucide-react';
import { Link } from 'wouter';
import { api, post } from '../lib/api';
import { fail, toast } from '../lib/store';
import { outcomeFor, resultText } from '../lib/types';
import type { GameRecord } from '../lib/types';
import { ago } from './ui';

const ICON = { ranked: Trophy, casual: Swords, bot: Bot, import: Globe };
export async function shareGame(g: { id: string }) {
  try {
    await post(`/api/games/${g.id}/share`);
    const url = `${location.origin}/review/${g.id}`;
    await navigator.clipboard.writeText(url).then(() => toast('Link copied. Anyone with it can view this game.', 'good'), () => toast(url));
  } catch (e) { fail(e); }
}

export function GameRow({ g, full, onDeleted }: { g: GameRecord; full?: boolean; onDeleted?: () => void }) {
  const Icon = ICON[g.mode];
  const o = outcomeFor(g, g.you);
  const p = (s: GameRecord['white'], c: 'w' | 'b') => <span className={g.you === c ? 'me' : ''}><i className={`dot-${c}`} />{s.name}{s.rating != null && <small>{s.rating}</small>}</span>;
  const diff = g.you === 'w' ? g.white.diff : g.you === 'b' ? g.black.diff : null;
  return (
    <div className="gamerow">
      <Link href={`/review/${g.id}`}>
        <Icon size={18} aria-label={g.mode} />
        <div className="who">{p(g.white, 'w')}{p(g.black, 'b')}</div>
        <div className="what"><b className={o ?? ''}>{resultText(g.result, g.reason, g.you)}{diff ? ` (${diff > 0 ? '+' : ''}${diff})` : ''}</b><small>{g.opening ?? 'Unknown opening'}</small></div>
        <div className="acc">{g.accuracy != null ? <><b>{Math.round(g.accuracy)}%</b><small>accuracy</small></> : <small className="todo">{g.mine ? 'Review' : 'View'}</small>}</div>
        <div className="when"><small>{g.base != null ? `${g.base / 60}+${g.inc}` : g.mode === 'import' ? 'imported' : 'untimed'}</small><small>{ago(g.createdAt)}</small></div>
      </Link>
      {full && <div className="row-actions">
        <button className="icon-btn" title="Copy a link to this game" aria-label="Share" onClick={() => void shareGame(g)}><Share2 size={16} /></button>
        <a className="icon-btn" title="Download PGN" aria-label="Download PGN" href={`/api/games/${g.id}/pgn`} download><Download size={16} /></a>
        {(g.mode === 'bot' || g.mode === 'import') && <button className="icon-btn" title="Delete" aria-label="Delete" onClick={() => { if (confirm('Delete this game and its review?')) api('DELETE', `/api/games/${g.id}`).then(onDeleted, fail); }}><Trash2 size={16} /></button>}
      </div>}
    </div>
  );
}
