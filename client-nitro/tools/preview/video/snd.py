"""Client sound logs (harness.Clock) -> stereo float arrays from the Wraith sound pack (48 kHz)."""
import sys, numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
SR = 48000
PACK = '/home/claude/sounds3/out/wav/'
FAMILY = {'hover': 3, 'click': 4, 'page': 2, 'type': 3}
_cache = {}

def wav(name):
    if name not in _cache:
        sr, x = wavfile.read(PACK + name + '.wav')
        x = x.astype(np.float64)
        if x.dtype.kind == 'i' or np.max(np.abs(x)) > 2: x /= 32768.0
        x = x.T if x.ndim == 2 else np.vstack([x, x])
        if sr != SR: x = np.vstack([resample_poly(c, SR, sr) for c in x])
        _cache[name] = x
    return _cache[name]

def pitched(x, p):
    if abs(p - 1) < 0.01: return x
    n = int(len(x[0]) / p)
    idx = np.arange(n) * p
    return np.vstack([np.interp(idx, np.arange(len(c)), c) for c in x])

def place(dst, src, at):
    i = int(round(at * SR))
    if i < 0: src = src[:, -i:]; i = 0
    j = min(dst.shape[1], i + src.shape[1])
    if j > i: dst[:, i:j] += src[:, :j - i]

def render_log(path, dur, base=5.0, gain=1.0):
    """The clip's UI sounds: ids ui.X -> pack WAVs, pitch and volume as played; repeated hovers thinned."""
    out = np.zeros((2, int(dur * SR) + 1))
    count, last = {}, {}
    for line in open(path):
        parts = line.split()
        if len(parts) < 4: continue
        t, ident, p, v = float(parts[0]) - base, parts[1], float(parts[2]), float(parts[3])
        name = ident.split('.', 1)[-1]
        fam = FAMILY.get(name)
        if name == 'hover' and t - last.get('hover', -9) < 0.14: continue
        last[name] = t
        if fam:
            count[name] = count.get(name, 0) + 1
            name = f'{name}{(count[name] - 1) % fam + 1}'
        try: x = wav(name)
        except FileNotFoundError: print('missing', name, file=sys.stderr); continue
        place(out, pitched(x, p) * v * gain, t)
    return out

def save(path, x):
    y = np.clip(x, -1, 1)
    wavfile.write(path, SR, (y.T * 32767).astype(np.int16))

if __name__ == '__main__':
    log, out, dur = sys.argv[1], sys.argv[2], float(sys.argv[3])
    save(out, render_log(log, dur))
