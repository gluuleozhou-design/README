import { copyFileSync, existsSync, mkdirSync, statSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, join } from 'node:path';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';
import type { Plugin } from 'vite';

/** Puts the Stockfish builds next to the app so workers can load them from the same origin. */
function engines(): Plugin {
  return {
    name: 'tactic-engines',
    buildStart() {
      const bin = join(dirname(createRequire(import.meta.url).resolve('stockfish')), 'bin');
      const out = join(import.meta.dirname, 'public/engine');
      mkdirSync(out, { recursive: true });
      for (const f of ['stockfish-19-lite-single', 'stockfish-19-lite', 'stockfish-19']) for (const ext of ['js', 'wasm']) {
        const [from, to] = [join(bin, `${f}.${ext}`), join(out, `${f}.${ext}`)];
        if (!existsSync(to) || statSync(to).size !== statSync(from).size) copyFileSync(from, to);
      }
    },
  };
}

const isolation = { 'Cross-Origin-Opener-Policy': 'same-origin', 'Cross-Origin-Embedder-Policy': 'require-corp', 'Cross-Origin-Resource-Policy': 'same-origin' };
const api = `http://127.0.0.1:${process.env.PORT ?? 8787}`;

export default defineConfig({
  plugins: [react(), engines()],
  server: { port: 5173, headers: isolation, proxy: { '/api': api, '/ws': { target: api, ws: true } } },
  build: { target: 'es2023', chunkSizeWarningLimit: 700 },
});
