import { useCallback, useEffect, useState } from 'react';
import { create } from 'zustand';
import { api, ApiError, get } from './api';

export interface Me { id: string; username: string; email: string; plan: 'free' | 'premium'; settings: Partial<Settings>; bio: string; avatarRev: number; createdAt: string }

export interface Settings {
  boardTheme: 'royal' | 'ice' | 'slate';
  coordinates: boolean;
  showLegal: boolean;
  animations: boolean;
  sound: boolean;
  premoves: boolean;
  confirmResign: boolean;
  autoQueen: boolean;
  background3d: boolean;
  directConnections: boolean;
  evalView: 'white' | 'turn';
  analysisEngine: 'lite' | 'full';
  analysisLines: number;
  analysisThreads: number;
  analysisHash: number;
  analysisMode: AnalysisMode;
  reviewMode: AnalysisMode;
  autoReview: boolean;
}
export type AnalysisMode = 'quick' | 'deep' | 'maximum';
export const cores = Math.max(1, navigator.hardwareConcurrency || 2);
export const DEFAULTS: Settings = {
  boardTheme: 'royal', coordinates: true, showLegal: true, animations: true, sound: true, premoves: true, confirmResign: true, autoQueen: false,
  background3d: true, directConnections: false, evalView: 'white', analysisEngine: 'lite', analysisLines: 3, analysisThreads: Math.min(4, Math.max(1, cores - 1)), analysisHash: 64,
  analysisMode: 'deep', reviewMode: 'quick', autoReview: true,
};
const KEY = 'tactic.settings';
const local = (): Partial<Settings> => { try { return JSON.parse(localStorage.getItem(KEY) ?? '{}'); } catch { return {}; } };

interface Session {
  user: Me | null;
  ready: boolean;
  offline: boolean;
  settings: Settings;
  toasts: { id: number; text: string; tone: 'info' | 'error' | 'good' }[];
  load(): Promise<void>;
  setUser(u: Me | null): void;
  patch(s: Partial<Settings>): void;
  toast(text: string, tone?: 'info' | 'error' | 'good'): void;
}
let toastId = 0;
export const useSession = create<Session>((set, getState) => ({
  user: null, ready: false, offline: false, settings: { ...DEFAULTS, ...local() }, toasts: [],
  async load() {
    try {
      const { user } = await get<{ user: Me | null }>('/api/me');
      getState().setUser(user);
      set({ ready: true, offline: false });
    } catch (e) {
      set({ ready: true, offline: e instanceof ApiError && e.status === 0 });
    }
  },
  setUser(user) {
    set((s) => ({ user, settings: { ...s.settings, ...(user?.settings ?? {}) } }));
  },
  patch(p) {
    const settings = { ...getState().settings, ...p };
    set({ settings });
    localStorage.setItem(KEY, JSON.stringify(settings));
    if (getState().user) api('PATCH', '/api/me', { settings: p }).catch(() => undefined);
  },
  toast(text, tone = 'info') {
    const id = ++toastId;
    set((s) => ({ toasts: [...s.toasts.slice(-3), { id, text, tone }] }));
    setTimeout(() => set((s) => ({ toasts: s.toasts.filter((t) => t.id !== id) })), tone === 'error' ? 6000 : 3500);
  },
}));
export const toast = (t: string, tone?: 'info' | 'error' | 'good') => useSession.getState().toast(t, tone);
export const fail = (e: unknown) => toast(e instanceof Error ? e.message : 'Something went wrong.', 'error');
export const useSetting = <K extends keyof Settings>(k: K) => useSession((s) => s.settings[k]);

/** Loads JSON for a view. `reload` refetches while keeping the current data on screen. */
export function useApi<T>(path: string | null): { data: T | null; error: string | null; loading: boolean; reload: () => void } {
  const [state, setState] = useState<{ path: string | null; data: T | null; error: string | null }>({ path: null, data: null, error: null });
  const [n, setN] = useState(0);
  useEffect(() => {
    if (!path) return;
    let live = true;
    get<T>(path).then((data) => live && setState({ path, data, error: null }), (e: Error) => live && setState((s) => ({ path, data: s.path === path ? s.data : null, error: e.message })));
    return () => { live = false; };
  }, [path, n]);
  const current = state.path === path;
  return { data: current ? state.data : null, error: current ? state.error : null, loading: !!path && !current, reload: useCallback(() => setN((x) => x + 1), []) };
}
