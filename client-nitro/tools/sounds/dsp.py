"""Small DSP kit for the Wraith sound pack (48 kHz, float, stereo arrays shaped (2, n))."""
import numpy as np
import scipy.signal as ss

SR = 48000
rng = np.random.default_rng(1107)


def n(sec):
    return max(1, int(round(SR * sec)))


def T(sec):
    return np.arange(n(sec)) / SR


def expenv(sec, attack=0.001, tau=0.1, hold=0.0):
    x = T(sec)
    a = np.clip(x / max(attack, 1e-6), 0, 1)
    return a * np.exp(-np.maximum(x - attack - hold, 0) / tau)


def bell_env(sec, attack, release):
    x = T(sec)
    a = np.clip(x / max(attack, 1e-6), 0, 1) ** 2
    r = np.exp(-np.maximum(x - attack, 0) / release)
    return a * r


def osc(freq, sec, kind='sine', phase=0.0):
    """freq: number or array (Hz per sample)."""
    N = n(sec)
    f = np.full(N, float(freq)) if np.isscalar(freq) else np.asarray(freq)[:N]
    ph = 2 * np.pi * np.cumsum(f) / SR + phase
    if kind == 'sine':
        return np.sin(ph)
    if kind == 'tri':
        return 2 / np.pi * np.arcsin(np.sin(ph))
    if kind == 'saw':  # band-limited-ish: a few harmonics
        out = np.zeros(N)
        for k in range(1, 9):
            out += np.sin(ph * k) / k * (1 if np.all(f * k < SR / 2.2) else 0)
        return out * 0.6
    raise ValueError(kind)


def glide(f0, f1, sec, tau=None):
    """Frequency curve from f0 to f1 (exponential if tau else log-linear)."""
    x = T(sec)
    if tau:
        return f1 + (f0 - f1) * np.exp(-x / tau)
    return f0 * (f1 / f0) ** (x / sec)


def noise(sec, color='white'):
    N = n(sec)
    w = rng.standard_normal(N)
    if color == 'white':
        return w
    F = np.fft.rfft(w)
    fr = np.fft.rfftfreq(N, 1 / SR)
    fr[0] = fr[1]
    F = F / (np.sqrt(fr) if color == 'pink' else fr)
    y = np.fft.irfft(F, N)
    return y / (np.std(y) + 1e-12)


def _sos(kind, f, q=0.707, order=2):
    nyq = SR / 2
    if kind == 'lp':
        return ss.butter(order, min(f, nyq * 0.98), 'low', fs=SR, output='sos')
    if kind == 'hp':
        return ss.butter(order, max(f, 10), 'high', fs=SR, output='sos')
    if kind == 'bp':
        lo, hi = f
        return ss.butter(order, [max(lo, 10), min(hi, nyq * 0.98)], 'band', fs=SR, output='sos')
    raise ValueError(kind)


def lp(x, f, order=2):
    return ss.sosfilt(_sos('lp', f, order=order), x, axis=-1)


def hp(x, f, order=2):
    return ss.sosfilt(_sos('hp', f, order=order), x, axis=-1)


def bp(x, lo, hi, order=2):
    return ss.sosfilt(_sos('bp', (lo, hi), order=order), x, axis=-1)


def sweep(x, f0, f1, kind='lp', width=0.6, block=256, curve='log'):
    """Time-varying filter: lp/hp cutoff or bp centre moving from f0 to f1."""
    N = x.shape[-1]
    out = np.zeros_like(x)
    zi = None
    for i in range(0, N, block):
        frac = min(1, (i + block / 2) / N)
        f = f0 * (f1 / f0) ** frac if curve == 'log' else f0 + (f1 - f0) * frac
        if kind == 'bp':
            sos = _sos('bp', (f * (1 - width / 2), f * (1 + width / 2)))
        else:
            sos = _sos(kind, f)
        if zi is None:
            zi = np.zeros((sos.shape[0], 2))
        out[i:i + block], zi = ss.sosfilt(sos, x[i:i + block], zi=zi)
    return out


def sat(x, drive=1.5):
    return np.tanh(drive * x) / np.tanh(drive)


def place(dst, src, at):
    """Add src into dst (same channel layout) starting at `at` seconds, growing dst if needed."""
    i = n(at) if at > 0 else 0
    need = i + src.shape[-1]
    if need > dst.shape[-1]:
        pad = [(0, 0)] * (dst.ndim - 1) + [(0, need - dst.shape[-1])]
        dst = np.pad(dst, pad)
    if dst.ndim == 1:
        dst[i:need] += src
    else:
        dst[:, i:need] += src
    return dst


def mono_mix(*parts):
    out = np.zeros(1)
    for p in parts:
        if isinstance(p, tuple):
            src, at = p
        else:
            src, at = p, 0
        out = place(out, src, at)
    return out


def stereo(x, pan=0.0, width=0.0):
    """Constant-power pan; width adds a tiny Haas offset for space."""
    a = (pan + 1) * np.pi / 4
    L, R = x * np.cos(a), x * np.sin(a)
    if width > 0:
        d = n(0.00035 * width)
        R = np.concatenate([np.zeros(d), R])[:len(x)]
    return np.vstack([L, R])


def stereo_pan_env(x, pan_from, pan_to):
    p = np.linspace(pan_from, pan_to, len(x))
    a = (p + 1) * np.pi / 4
    return np.vstack([x * np.cos(a), x * np.sin(a)])


def st_mix(*parts):
    out = np.zeros((2, 1))
    for p in parts:
        src, at = p if isinstance(p, tuple) else (p, 0)
        if src.ndim == 1:
            src = stereo(src)
        out = place(out, src, at)
    return out


_ir_cache = {}


def ir(rt=1.4, sec=None, damp=5000, predelay=0.012, bright=0.12, seed=3):
    key = (rt, sec, damp, predelay, bright, seed)
    if key in _ir_cache:
        return _ir_cache[key]
    sec = sec or rt * 1.25
    g = np.random.default_rng(seed)
    t = T(sec)
    chans = []
    for ch in range(2):
        w = g.standard_normal(len(t))
        decay = np.exp(-6.9 * t / rt)
        dark = lp(w, damp) * decay
        lite = w * decay
        mixw = np.exp(-t / bright)
        r = lite * mixw + dark * (1 - mixw)
        r = np.concatenate([np.zeros(n(predelay)), r])[:len(t)]
        for d, gain in [(0.007, 0.55), (0.013, 0.42), (0.021, 0.33), (0.029, 0.27), (0.043, 0.2)]:
            k = n(predelay + d * (1 + 0.13 * ch))
            if k < len(r):
                r[k] += gain * (1 if (ch + int(d * 1000)) % 2 else -1)
        chans.append(r)
    out = np.vstack(chans)
    out /= np.sqrt(np.sum(out ** 2) / 2)
    _ir_cache[key] = out
    return out


def reverb(st, wet=0.2, **kw):
    if st.ndim == 1:
        st = stereo(st)
    r = ir(**kw)
    tail = np.vstack([ss.fftconvolve(st[c], r[c]) for c in range(2)])
    dry = np.pad(st, ((0, 0), (0, tail.shape[1] - st.shape[1])))
    return dry * (1 - wet * 0.35) + tail * wet


def echo(st, taps):
    """taps: (delay s, gain, lowpass Hz). Ping-pongs between channels."""
    if st.ndim == 1:
        st = stereo(st)
    out = st.copy()
    for i, (d, g, f) in enumerate(taps):
        s = lp(st, f) * g
        if i % 2 == 0:
            s = s[::-1]  # swap L/R for ping-pong
        out = place(out, s, d)
    return out


def fade_out(st, sec=0.02):
    k = n(sec)
    if st.shape[-1] > k:
        st[..., -k:] *= np.linspace(1, 0, k)
    return st


def trim(st, floor_db=-70):
    lin = 10 ** (floor_db / 20) * np.max(np.abs(st))
    idx = np.where(np.max(np.abs(st), axis=0) > lin)[0]
    end = idx[-1] + n(0.02) if len(idx) else st.shape[-1]
    return fade_out(st[:, :min(end, st.shape[-1])], 0.03)


def norm(st, peak_db=-1.0):
    p = np.max(np.abs(st)) + 1e-12
    return st * (10 ** (peak_db / 20) / p)


def grains(sec, rate_curve, make, seed=None):
    """Scatter short grains: rate_curve(t)->grains/sec, make()->(mono grain)."""
    g = np.random.default_rng(seed)
    out = np.zeros(n(sec) + n(0.3))
    t = 0.0
    while t < sec:
        r = max(rate_curve(t), 0.01)
        t += g.exponential(1 / r)
        if t >= sec:
            break
        gr = make(g, t)
        i = n(t)
        out[i:i + len(gr)] += gr[:len(out) - i]
    return out
