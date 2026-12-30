// Talks UCI to the engine process. One search at a time; a newer request cancels an older one.
const { spawn } = require('child_process');
const { EventEmitter } = require('events');
const readline = require('readline');

class UciEngine extends EventEmitter {
  constructor(file) {
    super();
    this.file = file;
    this.pending = null;
    this.lastError = '';
  }

  start() {
    if (this.proc) return this.ready;
    this.ready = new Promise((resolve, reject) => {
      const proc = spawn(this.file, [], { windowsHide: true });
      this.proc = proc;
      const fail = (message) => {
        if (this.proc !== proc) return;
        this.proc = null;
        reject(new Error(message));
        if (this.pending) this.pending.reject(new Error(message));
        this.pending = null;
      };
      proc.on('error', (e) => fail(`The engine could not start: ${e.message}`));
      proc.on('exit', (code) => fail(this.lastError || `The engine stopped unexpectedly (code ${code}).`));
      proc.stdin.on('error', () => {});
      readline.createInterface({ input: proc.stdout }).on('line', (line) => this.onLine(line, resolve));
      this.send('uci');
      this.send('isready');
    });
    this.ready.catch(() => {});
    return this.ready;
  }

  send(line) {
    if (this.proc) this.proc.stdin.write(line + '\n');
  }

  onLine(line, resolveReady) {
    if (line === 'readyok') return this.lastError ? null : resolveReady();
    if (line.startsWith('info string')) {
      const text = line.slice(12);
      if (text.startsWith('error: ')) this.lastError = text.slice(7);
      if (text.startsWith('using ')) this.emit('device', text.slice(6));
      return;
    }
    if (line.startsWith('info ')) {
      if (this.pending && !this.pending.cancelled) this.emit('info', parseInfo(line));
      return;
    }
    if (line.startsWith('bestmove') && this.pending) {
      const p = this.pending;
      this.pending = null;
      const move = line.split(' ')[1];
      if (p.cancelled) p.resolve(null);
      else if (!move || move === '0000') p.reject(new Error(this.lastError || 'The engine found no move.'));
      else p.resolve(move);
    }
  }

  // Resolves to a move in UCI notation, or null if the search was cancelled.
  async search(moves, movetime) {
    await this.cancel();
    await this.start();
    return new Promise((resolve, reject) => {
      this.pending = { resolve, reject, cancelled: false };
      this.send('position startpos' + (moves.length ? ' moves ' + moves.join(' ') : ''));
      this.send(`go movetime ${movetime}`);
    });
  }

  async cancel() {
    const p = this.pending;
    if (!p) return;
    p.cancelled = true;
    await new Promise((done) => {
      const { resolve, reject } = p;
      p.resolve = (m) => { resolve(m); done(); };
      p.reject = (e) => { reject(e); done(); };
      this.send('stop');
    });
  }

  quit() {
    const proc = this.proc;
    this.proc = null;
    if (!proc) return;
    proc.stdin.write('quit\n');
    setTimeout(() => proc.kill(), 1000).unref();
  }
}

function parseInfo(line) {
  const t = line.split(' ');
  const after = (k) => t[t.indexOf(k) + 1];
  const wdl = t.indexOf('wdl');
  return {
    nodes: Number(after('nodes')),
    nps: Number(after('nps')),
    mate: t.includes('mate') ? Number(after('mate')) : null,
    cp: t.includes('cp') ? Number(after('cp')) : null,
    wdl: wdl >= 0 ? t.slice(wdl + 1, wdl + 4).map(Number) : null,
    pv: t.includes('pv') ? t.slice(t.indexOf('pv') + 1) : [],
  };
}

module.exports = { UciEngine, parseInfo };
