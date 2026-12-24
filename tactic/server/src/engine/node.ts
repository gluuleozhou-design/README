import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import { createInterface } from 'node:readline';
import { UciEngine } from '@tactic/shared/uci';

const require = createRequire(import.meta.url);
type Flavour = 'lite-single' | 'lite' | 'single' | 'full';

/** Runs the same Stockfish build the browser uses, in its own process. */
export async function spawnEngine(options: Record<string, string | number | boolean> = {}, flavour: Flavour = 'lite-single'): Promise<UciEngine> {
  const path = (require('stockfish') as { findEngine(f: string): string }).findEngine(flavour);
  const child = spawn(process.execPath, [path], { stdio: ['pipe', 'pipe', 'ignore'] });
  const engine = new UciEngine({
    send: (l) => child.stdin.write(l + '\n'),
    onLine: (h) => createInterface({ input: child.stdout }).on('line', h),
    terminate: () => child.kill(),
  });
  child.stdin.on('error', () => undefined);
  await engine.init(options);
  return engine;
}
