import { useEffect, useState } from 'react';
import { epd } from '@tactic/shared/san';
import { get } from './api';

export type Names = Record<string, [string, string]>;
let names: Names | null = null;
let loading: Promise<Names> | null = null;
export const loadBook = () => (loading ??= get<Names>('/api/openings/names').then((n) => (names = n), () => { loading = null; return (names = {}); }));
export const inBook = (fen: string) => !!names?.[epd(fen)];
export function openingOf(fens: string[]): string | null {
  for (let i = fens.length - 1; i >= 0; i--) {
    const n = names?.[epd(fens[i])];
    if (n) return n[1];
  }
  return null;
}
export function useBook(): boolean {
  const [ok, setOk] = useState(!!names);
  useEffect(() => { void loadBook().then(() => setOk(true)); }, []);
  return ok;
}
