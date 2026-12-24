import { useSession } from './store';

let ctx: AudioContext | null = null;
/** Short synthesised wood and bell sounds, so there are no audio files to load. */
function tap(freq: number, dur: number, gain: number, type: OscillatorType = 'triangle', at = 0) {
  const c = (ctx ??= new AudioContext());
  const t = c.currentTime + at;
  const o = c.createOscillator();
  const g = c.createGain();
  o.type = type;
  o.frequency.setValueAtTime(freq, t);
  o.frequency.exponentialRampToValueAtTime(freq * 0.6, t + dur);
  g.gain.setValueAtTime(gain, t);
  g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
  o.connect(g).connect(c.destination);
  o.start(t);
  o.stop(t + dur);
}
export type Sound = 'move' | 'capture' | 'check' | 'good' | 'bad' | 'start' | 'end' | 'low';
export function play(s: Sound) {
  if (!useSession.getState().settings.sound) return;
  try {
    if (ctx?.state === 'suspended') void ctx.resume();
    switch (s) {
      case 'move': tap(210, 0.07, 0.22); break;
      case 'capture': tap(300, 0.05, 0.25, 'square'); tap(160, 0.09, 0.2, 'triangle', 0.02); break;
      case 'check': tap(210, 0.07, 0.2); tap(620, 0.12, 0.1, 'sine', 0.04); break;
      case 'good': tap(523, 0.12, 0.12, 'sine'); tap(784, 0.2, 0.12, 'sine', 0.09); break;
      case 'bad': tap(196, 0.18, 0.14, 'sine'); break;
      case 'start': tap(392, 0.12, 0.12, 'sine'); tap(523, 0.18, 0.12, 'sine', 0.1); break;
      case 'end': tap(523, 0.16, 0.12, 'sine'); tap(392, 0.3, 0.12, 'sine', 0.13); break;
      case 'low': tap(880, 0.08, 0.08, 'sine'); break;
    }
  } catch { /* audio is optional */ }
}
export const moveSound = (san: string) => play(/[+#]/.test(san) ? 'check' : san.includes('x') ? 'capture' : 'move');
