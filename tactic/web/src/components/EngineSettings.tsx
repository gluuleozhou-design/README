import { canThread } from '../lib/engine';
import { cores, useSession } from '../lib/store';
import type { AnalysisMode, Settings } from '../lib/store';
import { Segmented } from './ui';

export const ROW = ({ name, help, children }: { name: string; help?: string; children: React.ReactNode }) => <div className="setting"><span><b>{name}</b>{help && <small>{help}</small>}</span>{children}</div>;
export function EngineSettings() {
  const { settings: s, patch } = useSession();
  const num = (k: 'analysisLines' | 'analysisThreads' | 'analysisHash', values: number[]) => <select aria-label={k} value={s[k]} onChange={(e) => patch({ [k]: Number(e.target.value) })}>{values.map((v) => <option key={v}>{v}</option>)}</select>;
  return (
    <>
      <ROW name="Search" help="Quick stops at depth 14, Deep at 24. Maximum keeps going until you move on."><Segmented<AnalysisMode> label="Search" value={s.analysisMode} onChange={(v) => patch({ analysisMode: v })} options={[{ id: 'quick', name: 'Quick' }, { id: 'deep', name: 'Deep' }, { id: 'maximum', name: 'Maximum' }]} /></ROW>
      <ROW name="Evaluation" help="From White’s side, or from the side to move"><Segmented<Settings['evalView']> label="Evaluation perspective" value={s.evalView} onChange={(v) => patch({ evalView: v })} options={[{ id: 'white', name: 'White' }, { id: 'turn', name: 'Side to move' }]} /></ROW>
      <ROW name="Candidate lines">{num('analysisLines', [1, 2, 3, 4, 5])}</ROW>
      <ROW name="Processor threads" help={canThread ? `This device has ${cores}` : 'This browser only allows one'}>{num('analysisThreads', canThread ? Array.from({ length: Math.min(16, cores) }, (_, i) => i + 1) : [1])}</ROW>
      <ROW name="Memory (MB)">{num('analysisHash', [16, 32, 64, 128, 256])}</ROW>
      <ROW name="Engine" help="Full Stockfish is stronger, but downloads 99 MB once"><Segmented<Settings['analysisEngine']> label="Engine" value={canThread ? s.analysisEngine : 'lite'} onChange={(v) => patch({ analysisEngine: v })} options={canThread ? [{ id: 'lite', name: 'Light' }, { id: 'full', name: 'Full' }] : [{ id: 'lite', name: 'Light' }]} /></ROW>
    </>
  );
}
