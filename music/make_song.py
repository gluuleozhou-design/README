"""
"Velvet Drift" - funk / phonk / hip-hop instrumental.
Everything is synthesized from scratch (no samples, no presets):
  * 808 bass with glides, punch and gentle harmonic saturation
  * layered kick, snare, clap; 808-style metallic hats & crash
  * pitched 808-style cowbell lead (phonk signature) for the hook
  * FM electric piano (Rhodes-like) chords
  * G-funk style portamento "whistle" lead
  * funky clav plucks, warm pad, risers / impacts / tape stop
Key: G minor, 98 BPM, swung 16ths.
"""
import sys
import numpy as np
import soundfile as sf
from scipy import signal
from pedalboard import (Pedalboard, Reverb, Compressor, Limiter, Chorus, Delay,
                        HighpassFilter, LowpassFilter, PeakFilter, HighShelfFilter,
                        LowShelfFilter)

SR = 44100
BPM = 98
BEAT = 60.0 / BPM
S16 = BEAT / 4
BAR = BEAT * 4
SWING = 0.56
SW = 2 * (SWING - 0.5)
NBARS = 70
TAIL = 5.0
TOTAL = int((NBARS * BAR + TAIL) * SR)
rng = np.random.default_rng(1234)

OUT = sys.argv[1] if len(sys.argv) > 1 else "song.wav"
STEMDIR = sys.argv[2] if len(sys.argv) > 2 else None


# ----------------------------------------------------------------- helpers
def t_of(bar, step):
    """Absolute time (s) of a 16th-grid position, with swing applied."""
    pair = np.floor(step / 2.0)
    x = step - 2 * pair
    w = x * (1 + SW) if x < 1 else (1 + SW) + (x - 1) * (1 - SW)
    return bar * BAR + (2 * pair + w) * S16


def mtof(m):
    return 440.0 * 2 ** ((m - 69) / 12.0)


def new():
    return np.zeros((2, TOTAL))


def add(buf, sig, t, pan=0.0, gain=1.0):
    i = int(round(t * SR))
    if i >= TOTAL:
        return
    if sig.ndim == 1:
        a = (pan + 1) * np.pi / 4
        sig = np.vstack([sig * np.cos(a), sig * np.sin(a)]) * np.sqrt(2)
    n = min(sig.shape[1], TOTAL - i)
    if i < 0:
        sig = sig[:, -i:]
        n = min(sig.shape[1], TOTAL)
        i = 0
    buf[:, i:i + n] += gain * sig[:, :n]


def fade(x, fin=0.002, fout=0.01):
    n = x.shape[-1]
    a = min(int(fin * SR), n // 2)
    b = min(int(fout * SR), n // 2)
    if a > 0:
        x[..., :a] *= np.linspace(0, 1, a)
    if b > 0:
        x[..., -b:] *= np.linspace(1, 0, b)
    return x


def sos_filt(x, kind, freq, order=2):
    sos = signal.butter(order, freq, kind, fs=SR, output='sos')
    return signal.sosfilt(sos, x, axis=-1)


def square_bl(f, t, fmax=15000.0):
    y = np.zeros_like(t)
    k = 1
    while k * f < fmax:
        y += np.sin(2 * np.pi * k * f * t) / k
        k += 2
    return y * (4 / np.pi)


def sweep_filter(x, fc_curve, kind='low', block=256):
    """Time-varying 2nd-order filter (stereo). fc_curve length == x.shape[1]."""
    N = x.shape[1]
    out = np.zeros_like(x)
    zi = np.zeros((2, 1, 2))
    for s in range(0, N, block):
        e = min(N, s + block)
        fc = float(np.clip(fc_curve[(s + e) // 2], 20, SR * 0.45))
        sos = signal.butter(2, fc, kind, fs=SR, output='sos')
        for c in range(2):
            out[c, s:e], zi[c] = signal.sosfilt(sos, x[c, s:e], zi=zi[c])
    return out


def seg(b0, b1):
    return int(b0 * BAR * SR), int(b1 * BAR * SR)


# ------------------------------------------------------------- instruments
def kick(vel=1.0):
    d = 0.5
    t = np.arange(int(d * SR)) / SR
    f = 47 + 125 * np.exp(-t / 0.032) + 40 * np.exp(-t / 0.006)
    ph = 2 * np.pi * np.cumsum(f) / SR
    body = np.sin(ph) * (np.exp(-t / 0.2))
    click = sos_filt(rng.standard_normal(len(t)), 'bandpass', [1500, 8000]) * np.exp(-t / 0.0035) * 0.22
    knock = np.sin(2 * np.pi * 180 * t) * np.exp(-t / 0.018) * 0.25
    y = body + click + knock
    y = np.tanh(1.4 * y) / np.tanh(1.4)
    return fade(y * vel, 0.0005, 0.03)


def snare(vel=1.0):
    d = 0.4
    t = np.arange(int(d * SR)) / SR
    f = 178 + 40 * np.exp(-t / 0.01)
    body = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t / 0.055) * 0.55
    body += np.sin(2 * np.pi * 330 * t) * np.exp(-t / 0.03) * 0.2
    nz = rng.standard_normal((2, len(t)))
    nz = sos_filt(nz, 'bandpass', [1800, 9500], 2)
    nz = nz * (np.exp(-t / 0.13) * 0.75 + np.exp(-t / 0.012) * 0.5)
    y = nz + body
    y = np.tanh(1.2 * y) / np.tanh(1.2)
    return fade(y * vel, 0.0005, 0.04)


def clap(vel=1.0):
    d = 0.45
    t = np.arange(int(d * SR)) / SR
    env = np.zeros_like(t)
    for k, off in enumerate([0.0, 0.009, 0.019, 0.028]):
        tt = np.clip(t - off, 0, None)
        env += (t >= off) * np.exp(-tt / (0.0055 if k < 3 else 0.11)) * (0.8 if k < 3 else 1.0)
    nz = rng.standard_normal((2, len(t)))
    nz = sos_filt(nz, 'bandpass', [900, 6500], 2)
    y = nz * env
    return fade(y * vel * 0.8, 0.0003, 0.04)


METAL_F = np.array([205.3, 304.4, 369.6, 522.7, 540.0, 800.0])
_t1 = np.arange(int(2.5 * SR)) / SR
_metal = sum(square_bl(f * 1.0, _t1, 16000) for f in METAL_F) / 6
HAT_BASE = sos_filt(sos_filt(_metal, 'highpass', 7200, 4), 'lowpass', 15000, 4)
HAT_BASE = HAT_BASE / np.max(np.abs(HAT_BASE))
_metal2 = sum(square_bl(f * 1.37, _t1, 16000) for f in METAL_F) / 6
CRASH_BASE = sos_filt(_metal2 * 0.6 + rng.standard_normal(len(_t1)) * 0.4, 'highpass', 4200, 4)
CRASH_BASE /= np.max(np.abs(CRASH_BASE))


def hat(vel=1.0, open_=False):
    d = 0.45 if open_ else 0.09
    n = int(d * SR)
    t = np.arange(n) / SR
    env = np.exp(-t / (0.16 if open_ else 0.022))
    y = HAT_BASE[:n] * env + sos_filt(rng.standard_normal(n), 'highpass', 9000) * env * 0.15
    return fade(y * vel, 0.0003, 0.01)


def crash(vel=1.0):
    n = len(CRASH_BASE)
    t = np.arange(n) / SR
    env = np.exp(-t / 0.75) * (1 - np.exp(-t / 0.002))
    L = CRASH_BASE * env
    R = np.roll(CRASH_BASE, 997) * env
    return fade(np.vstack([L, R]) * vel, 0.0005, 0.2)


_cow_cache = {}


def cowbell(note, vel=1.0):
    if note not in _cow_cache:
        d = 0.55
        t = np.arange(int(d * SR)) / SR
        f = mtof(note)
        y = square_bl(f, t, 14000) * 0.6 + square_bl(f * 1.4815, t, 14000) * 0.4
        y = sos_filt(y, 'bandpass', [f * 0.9, min(f * 5.5, 15000)], 2)
        env = 0.3 * np.exp(-t / 0.010) + 0.7 * np.exp(-t / 0.17)
        y = y * env
        y = np.tanh(1.3 * y / (np.max(np.abs(y)) + 1e-9))
        y = y / np.max(np.abs(y))
        _cow_cache[note] = fade(y, 0.0008, 0.05)
    return _cow_cache[note] * vel


def epiano(note, dur, vel=0.8):
    """FM electric piano, Rhodes-like."""
    f = mtof(note)
    rel = 0.35
    n = int((dur + rel) * SR)
    t = np.arange(n) / SR
    decay = 2.4 * (220 / f) ** 0.35
    amp = np.exp(-t / decay)
    off = int(dur * SR)
    if off < n:
        amp[off:] *= np.exp(-(t[off:] - dur) / 0.09)
    idx = (0.6 + 1.6 * vel) * np.exp(-t / 0.35) + 0.35
    out = np.zeros((2, n))
    for c, det in enumerate([-3.0, 3.0]):
        fc = f * 2 ** (det / 1200)
        ph = 2 * np.pi * fc * t
        y = np.sin(ph + idx * np.sin(ph))
        y += 0.18 * np.sin(2 * np.pi * fc * 7.0 * t) * np.exp(-t / 0.04) * vel  # tine
        y += 0.25 * np.sin(ph * 0.5 + 0.0) * 0  # placeholder for warmth (off)
        out[c] = y * amp
    out *= vel
    return fade(out, 0.002, 0.02)


def clav(note, vel=1.0):
    d = 0.22
    t = np.arange(int(d * SR)) / SR
    f = mtof(note)
    fc = 350 + 4200 * np.exp(-t / 0.035)
    y = np.zeros_like(t)
    k = 1
    while k * f < 12000:
        w = (1.0 / k) / np.sqrt(1 + (k * f / fc) ** 4)
        if k % 2 == 0:
            w *= 0.55  # slightly hollow, pulse-like
        y += w * np.sin(2 * np.pi * k * f * t)
        k += 1
    y *= np.exp(-t / 0.07)
    return fade(y * vel, 0.001, 0.02)


def pad(notes, dur):
    rel = 1.2
    n = int((dur + rel) * SR)
    t = np.arange(n) / SR
    env = 1 - np.exp(-t / 0.5)
    off = int(dur * SR)
    env[off:] *= np.exp(-(t[off:] - dur) / 0.4)
    out = np.zeros((2, n))
    for m in notes:
        f0 = mtof(m)
        for c in range(2):
            for det in ([-9, 4] if c == 0 else [-4, 9]):
                f = f0 * 2 ** (det / 1200)
                ph0 = rng.uniform(0, 2 * np.pi)
                k = 1
                while k * f < 6000:
                    w = (1.0 / k) / (1 + (k * f / 1400) ** 2)
                    out[c] += w * np.sin(2 * np.pi * k * f * t + ph0 * k)
                    k += 1
    out *= env / (len(notes) * 2)
    return fade(out, 0.01, 0.05)


def render_808(notes):
    """notes: list of (t_start, t_end, midi, glide). Returns (start_time, mono signal)."""
    notes = sorted(notes)
    t0 = notes[0][0]
    t1 = notes[-1][1] + 0.4
    N = int((t1 - t0) * SR)
    f = np.full(N, mtof(notes[0][2]))
    a = np.zeros(N)
    prev_f = None
    prev_end = -1
    for j, (ts, te, m, g) in enumerate(notes):
        i0 = int((ts - t0) * SR)
        i1 = min(N, int((te - t0) * SR))
        L = i1 - i0
        t = np.arange(L) / SR
        ft = mtof(m)
        if g and prev_f is not None:
            lf = np.log(ft) + (np.log(prev_f) - np.log(ft)) * np.exp(-t / 0.05)
        else:
            lf = np.log(ft) + np.log(1 + 0.5 * np.exp(-t / 0.010))
        f[i0:i1] = np.exp(lf)
        if i1 < N:
            f[i1:] = ft
        env = 0.75 * np.exp(-t / 1.6) + 0.25
        legato_next = j + 1 < len(notes) and notes[j + 1][3] and abs(notes[j + 1][0] - te) < 1e-3
        if not (g and abs(ts - prev_end) < 1e-3):
            att = min(int(0.003 * SR), L)
            env[:att] *= np.linspace(0, 1, att)
        if not legato_next:
            r = min(int(0.012 * SR), L)
            env[-r:] *= np.linspace(1, 0, r)
        a[i0:i1] = env
        prev_f = ft
        prev_end = te
    ph = 2 * np.pi * np.cumsum(f) / SR
    s = np.sin(ph)
    y = np.tanh(1.7 * s + 0.22 * np.sin(2 * ph)) / np.tanh(1.7)
    y = sos_filt(y, 'lowpass', 1100, 2)
    return t0, y * a


def render_lead(notes, port=0.045):
    """G-funk style mono lead. notes: (t_start, t_end, midi). Returns (t0, stereo)."""
    notes = sorted(notes)
    t0 = notes[0][0]
    t1 = notes[-1][1] + 0.5
    N = int((t1 - t0) * SR)
    lf = np.full(N, np.log(mtof(notes[0][2])))
    a = np.zeros(N)
    vib = np.zeros(N)
    prev = None
    prev_end = -10
    for ts, te, m in notes:
        i0 = int((ts - t0) * SR)
        i1 = min(N, int((te - t0) * SR))
        L = i1 - i0
        t = np.arange(L) / SR
        tgt = np.log(mtof(m))
        legato = prev is not None and ts - prev_end < 0.03
        if legato:
            lf[i0:i1] = tgt + (prev - tgt) * np.exp(-t / port)
        else:
            lf[i0:i1] = tgt + np.log(2 ** (-0.6 / 12)) * np.exp(-t / 0.03)  # tiny scoop
        lf[i1:] = tgt
        vib[i0:i1] = np.clip((t - 0.18) / 0.25, 0, 1)
        env = np.ones(L)
        if not legato:
            att = min(int(0.012 * SR), L)
            env[:att] = np.linspace(0, 1, att)
        r = min(int(0.05 * SR), L // 2)
        env[-r:] *= np.linspace(1, 0.0, r) if True else 1
        a[i0:i1] = np.maximum(a[i0:i1], env)
        prev = tgt
        prev_end = te
    tt = np.arange(N) / SR
    lf = lf + vib * np.log(2 ** (0.22 / 12)) * np.sin(2 * np.pi * 5.6 * tt)
    ph = 2 * np.pi * np.cumsum(np.exp(lf)) / SR
    y = np.sin(ph) + 0.32 * np.sin(2 * ph) + 0.14 * np.sin(3 * ph) + 0.05 * np.sin(4 * ph)
    a = sos_filt(a, 'lowpass', 120, 1)  # smooth amp edges
    y = y * a
    y = sos_filt(y, 'lowpass', 5000, 2)
    return t0, y


def noise_riser(dur):
    n = int(dur * SR)
    t = np.arange(n) / SR
    x = rng.standard_normal((2, n))
    fc = 300 * (9000 / 300) ** (t / dur)
    y = sweep_filter(x, fc, 'high', 512)
    y = sweep_filter(y, fc * 3, 'low', 512)
    env = (t / dur) ** 2.2
    tone = np.sin(2 * np.pi * np.cumsum(180 * (1100 / 180) ** (t / dur)) / SR) * env * 0.12
    return fade(y * env + tone, 0.01, 0.005)


def impact():
    d = 2.2
    t = np.arange(int(d * SR)) / SR
    f = 30 + 45 * np.exp(-t / 0.15)
    y = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t / 0.7)
    return fade(y, 0.001, 0.2)


def crackle(dur, rate=18):
    n = int(dur * SR)
    y = np.zeros(n)
    k = rng.poisson(rate * dur)
    pos = rng.integers(0, n - 200, k)
    for p in pos:
        L = rng.integers(10, 60)
        y[p:p + L] += rng.uniform(-1, 1) * np.exp(-np.arange(L) / (L / 4)) * rng.uniform(0.2, 1)
    y = sos_filt(y, 'bandpass', [1200, 9000])
    hiss = sos_filt(rng.standard_normal(n), 'bandpass', [3000, 10000]) * 0.04
    return y + hiss


# ------------------------------------------------------------------- score
# Chord progressions (EP voicings + bass root)
GM9 = [58, 62, 65, 69]
EBM7 = [58, 62, 63, 67]
CM9 = [58, 62, 63, 67]
CM9B = [55, 58, 62, 63]  # alt Cm voicing (G3 Bb3 D4 Eb4) for B section color
D7B9 = [57, 60, 63, 66]
DSUS = [57, 60, 62, 67]
D7 = [57, 60, 62, 66]
HOOK_PROG = [GM9, EBM7, CM9, D7B9]
HOOK_ROOT = [43, 51, 48, 50]
B_PROG = [CM9B, GM9, EBM7, None]  # bar 4 = DSUS->D7
B_ROOT = [48, 43, 51, 50]

TRES = [0, 3, 6, 8, 11, 13]
HOOK = [
    (TRES, [74, 74, 77, 74, 72, 70]),
    (TRES, [75, 75, 79, 75, 74, 70]),
    (TRES, [72, 72, 75, 72, 70, 67]),
    ([0, 3, 6, 8, 10, 12, 14], [78, 75, 74, 72, 69, 72, 78]),
    (TRES, [74, 74, 77, 74, 72, 70]),
    (TRES, [75, 75, 79, 75, 74, 70]),
    (TRES, [72, 72, 75, 72, 70, 67]),
    (TRES, [81, 78, 74, 75, 74, 72]),
]
HOOK_VAR = list(HOOK)
HOOK_VAR[4] = (TRES, [74, 74, 77, 74, 77, 79])
HOOK_VAR[6] = (TRES, [72, 72, 75, 79, 77, 75])
HOOK_VAR[7] = ([0, 3, 6, 8, 10, 11, 13], [81, 78, 74, 75, 78, 79, 81])

LEAD_B = [
    [(2, 2, 72), (4, 2, 75), (6, 6, 79), (12, 2, 77), (14, 2, 75)],
    [(0, 6, 74), (6, 2, 70), (8, 8, 67)],
    [(2, 2, 70), (4, 2, 72), (6, 4, 74), (10, 2, 75), (12, 4, 79)],
    [(0, 6, 79), (6, 2, 81), (8, 8, 78)],
    [(2, 2, 72), (4, 2, 75), (6, 4, 79), (10, 2, 82), (12, 4, 79)],
    [(0, 6, 77), (6, 2, 74), (8, 8, 70)],
    [(2, 2, 70), (4, 2, 72), (6, 4, 74), (10, 2, 77), (12, 4, 75)],
    [(0, 4, 74), (4, 4, 72), (8, 4, 69), (12, 4, 66)],
]
LEAD_B2_LAST = [(0, 2, 74), (2, 2, 78), (4, 2, 81), (6, 2, 84), (8, 8, 86)]

COUNTER = [
    [(0, 10, 82), (10, 2, 81), (12, 4, 82)],
    [(0, 8, 79), (8, 4, 82), (12, 4, 86)],
    [(0, 10, 87), (10, 2, 86), (12, 4, 84)],
    [(0, 8, 81), (8, 8, 78)],
    [(0, 10, 82), (10, 2, 81), (12, 4, 82)],
    [(0, 8, 79), (8, 4, 82), (12, 4, 86)],
    [(0, 10, 87), (10, 2, 86), (12, 4, 84)],
    [(0, 4, 81), (4, 4, 84), (8, 8, 86)],
]

# 808 bar patterns (step, len, midi, glide)
B808_HOOK = [
    [(0, 7, 31, 'g1'), (7, 3, 31, 0), (10, 4, 31, 0), (14, 2, 43, 1)],
    [(0, 6, 39, 1), (6, 4, 39, 0), (10, 6, 39, 0)],
    [(0, 7, 36, 0), (7, 3, 36, 0), (10, 6, 36, 0)],
    [(0, 6, 38, 0), (6, 4, 38, 0), (10, 2, 45, 1), (12, 4, 38, 1)],
]
B808_B = [
    [(0, 7, 36, 0), (7, 3, 36, 0), (10, 4, 36, 0), (14, 2, 34, 1)],
    [(0, 6, 31, 1), (6, 4, 31, 0), (10, 3, 43, 1), (13, 3, 31, 1)],
    [(0, 7, 39, 0), (7, 3, 39, 0), (10, 6, 39, 0)],
    [(0, 6, 38, 0), (6, 2, 38, 0), (8, 4, 38, 0), (12, 2, 45, 1), (14, 2, 38, 1)],
]

# buses
kickb, snareb, clapb, hatb, crashb = new(), new(), new(), new(), new()
bassb, cowb, epb, leadb, clavb, padb, fxb, introb = new(), new(), new(), new(), new(), new(), new(), new()
kick_times = []


def K(bar, step, vel=1.0):
    t = t_of(bar, step)
    add(kickb, kick(vel), t)
    kick_times.append((t, vel))


def SN(bar, step, vel=1.0, withclap=True):
    t = t_of(bar, step)
    add(snareb, snare(vel), t)
    if withclap:
        add(clapb, clap(vel), t + 0.004)


def HH(bar, step, vel=0.7, open_=False, pan=0.25):
    add(hatb, hat(vel, open_), t_of(bar, step), pan=pan)


def CR(bar, vel=1.0):
    add(crashb, crash(vel), t_of(bar, 0))


def ep_chords(bar, chord, root, rhythm, vel=0.75, buf=None):
    buf = epb if buf is None else buf
    for st, ln, v in rhythm:
        t = t_of(bar, st)
        d = ln * S16 * 0.97
        for i, m in enumerate(chord):
            add(buf, epiano(m, d, vel * v * (0.9 + 0.05 * i)), t + i * 0.004)
        add(buf, epiano(root, d, vel * v * 0.7) * 0.8, t)


def cow_phrase(bar0, phrase, bars, vel=1.0, buf=None, octave=0):
    buf = cowb if buf is None else buf
    for k in bars:
        steps, notes = phrase[k % 8]
        for s, m in zip(steps, notes):
            acc = 1.0 if s in (0, 8) else (0.92 if s == 13 else 0.82)
            add(buf, cowbell(m + octave, vel * acc), t_of(bar0 + (k - bars[0]), s), pan=-0.08)


def bass_808(bar0, nbars, pats, first_glide=False):
    notes = []
    for b in range(nbars):
        for s, ln, m, g in pats[b % len(pats)]:
            ts = t_of(bar0 + b, s)
            te = t_of(bar0 + b, s + ln)
            if g == 'g1':
                g = 1 if (b > 0 or first_glide) else 0
            notes.append((ts, te, m, bool(g)))
    t0, y = render_808(notes)
    add(bassb, y, t0)


def lead_line(bar0, bars_notes, buf=None, gain=1.0, transpose=0):
    buf = leadb if buf is None else buf
    notes = []
    for b, bn in enumerate(bars_notes):
        for s, ln, m in bn:
            notes.append((t_of(bar0 + b, s), t_of(bar0 + b, s + ln) - 0.004, m + transpose))
    t0, y = render_lead(notes)
    add(buf, y * gain, t0)


def hook_drums(bar, k_in_phrase, fill=None, open_hats=False):
    kb = k_in_phrase % 4
    # kick follows 808
    kicks = {0: [0, 7, 10], 1: [0, 6, 10], 2: [0, 7, 10], 3: [0, 6, 10]}[kb]
    if kb == 3 and k_in_phrase % 8 == 7:
        kicks = [0, 6]
    for s in kicks:
        K(bar, s, 1.0 if s == 0 else 0.88)
    SN(bar, 4)
    SN(bar, 12)
    if kb in (1, 3):
        SN(bar, 15, 0.22, withclap=False)
    if kb == 2:
        SN(bar, 7, 0.18, withclap=False)
    for s in range(0, 16, 2):
        HH(bar, s, 0.75 if s % 4 == 0 else 0.55)
    HH(bar, 7, 0.3)
    if kb in (1, 3):
        HH(bar, 13, 0.28)
        for r in [14.0, 14.333, 14.667, 15.0, 15.333, 15.667]:
            HH(bar, r, 0.25 + 0.06 * (r - 14))
    if open_hats:
        for s in (2, 6, 10):
            HH(bar, s, 0.32, open_=True, pan=-0.3)
    if fill == 'small':
        for i, s in enumerate([13, 14, 15]):
            SN(bar, s, 0.35 + 0.15 * i, withclap=False)
    elif fill == 'big':
        for i, s in enumerate(range(8, 16)):
            SN(bar, s, 0.3 + 0.08 * i, withclap=(s % 2 == 0))


def b_drums(bar, k):
    kb = k % 4
    kicks = {0: [0, 7, 10], 1: [0, 6, 10, 13], 2: [0, 7, 10], 3: [0, 6, 8]}[kb]
    for s in kicks:
        K(bar, s, 1.0 if s == 0 else 0.85)
    SN(bar, 4)
    SN(bar, 12)
    SN(bar, 9, 0.16, withclap=False)
    if kb == 3:
        SN(bar, 15, 0.25, withclap=False)
    for s in range(16):
        v = 0.7 if s % 4 == 0 else (0.5 if s % 2 == 0 else 0.3)
        HH(bar, s, v)
    if kb == 1:
        for r in np.arange(10, 12, 1 / 3):
            HH(bar, r, 0.3)
    if kb == 3:
        for r in np.arange(14, 16, 0.25):
            HH(bar, r, 0.22 + 0.1 * (r - 14))
    HH(bar, 14, 0.3, open_=True, pan=-0.3)


# ---------------------------------------------------------------- arrange
# INTRO (bars 0-7)
for b in range(8):
    ch, rt = HOOK_PROG[b % 4], HOOK_ROOT[b % 4]
    if b < 4:
        ep_chords(b, ch, rt, [(0, 16, 1.0)], 0.7, buf=introb)
    else:
        ep_chords(b, ch, rt, [(0, 10, 1.0), (10, 6, 0.8)], 0.7, buf=introb)
for b in range(4, 8):
    for s in range(0, 16, 2):
        if b == 7 and s >= 12:
            continue
        HH(b, s, 0.45 if s % 4 == 0 else 0.3)
cow_phrase(4, HOOK, [0, 1, 2, 3], vel=2.6, buf=introb)
add(padb, pad([55, 58, 62, 65], BAR * 2), t_of(0, 0), gain=0.8)
add(padb, pad([55, 58, 62, 63], BAR * 2), t_of(2, 0), gain=0.8)
for i, s in enumerate(range(0, 12)):
    SN(7, s, 0.15 + 0.05 * i, withclap=False)
r = noise_riser(BAR * 1.75)
add(fxb, r * 0.5, t_of(6, 0))
rc = crash(0.8)[:, ::-1]
add(fxb, rc[:, -int(BAR / 4 * SR * 1.05):] * 0.7, t_of(8, 0) - BAR / 4 * 1.05)
add(fxb, np.vstack([crackle(BAR * 8)] * 2) * 0.12, 0)

# HOOK A (bars 8-23)
CR(8, 1.0)
add(fxb, impact() * 0.6, t_of(8, 0))
for k in range(16):
    b = 8 + k
    ch, rt = HOOK_PROG[k % 4], HOOK_ROOT[k % 4]
    ep_chords(b, ch, rt, [(0, 10, 1.0), (10, 6, 0.75)], 0.6)
    hook_drums(b, k, fill={7: 'small', 15: 'big'}.get(k))
cow_phrase(8, HOOK, list(range(8)))
cow_phrase(16, HOOK_VAR, list(range(8)))
bass_808(8, 15, B808_HOOK)
bass_808(23, 1, [[(0, 6, 38, 0), (6, 2, 38, 0), (8, 8, 38, 0)]])
CR(16, 0.6)

# B SECTION (bars 24-39)
CR(24, 0.9)
for k in range(16):
    b = 24 + k
    kb = k % 4
    if kb == 3:
        ep_chords(b, DSUS, 50, [(0, 8, 0.9)], 0.55)
        ep_chords(b, D7, 50, [(8, 8, 0.9)], 0.55)
        chord_now = D7
    else:
        ep_chords(b, B_PROG[kb], B_ROOT[kb], [(0, 14, 0.9), (14, 2, 0.6)], 0.55)
        chord_now = B_PROG[kb]
    # clav stabs (upper chord tones, an octave up)
    for s, v in [(2, 0.8), (7, 0.6), (10, 0.85), (14, 0.55)]:
        for i, m in enumerate(chord_now[1:]):
            add(clavb, clav(m + 12, v), t_of(b, s) + i * 0.002, pan=-0.45)
    if k == 15:
        b_drums(b, 2)
        for i, s in enumerate(range(8, 16)):
            SN(b, s, 0.3 + 0.08 * i, withclap=False)
    else:
        b_drums(b, k)
bass_808(24, 15, B808_B, first_glide=False)
bass_808(39, 1, [[(0, 6, 38, 0), (6, 2, 38, 0), (8, 6, 45, 0), (14, 2, 38, 1)]])
lead_line(24, LEAD_B)
lead_line(32, LEAD_B[:7] + [LEAD_B2_LAST])
lead_line(32, LEAD_B[:7] + [LEAD_B2_LAST], gain=0.22, transpose=-12)  # octave-down shadow
# cowbell arpeggio answer in 2nd half of B
for k in range(8, 16):
    b = 24 + k
    kb = k % 4
    ch = D7 if kb == 3 else B_PROG[kb]
    tones = sorted([m + 12 for m in ch])
    pat = [0, 2, 1, 3, 2, 1]
    for s, p in zip(TRES, pat):
        add(cowb, cowbell(tones[p], 0.42 if s else 0.5), t_of(b, s), pan=0.35)
CR(32, 0.6)

# BREAK (bars 40-47)
CR(40, 0.7)
for k in range(8):
    b = 40 + k
    ch, rt = HOOK_PROG[k % 4], HOOK_ROOT[k % 4]
    ep_chords(b, ch, rt, [(0, 16, 0.9)], 0.6)
    if b < 47:
        for s in range(0, 16, 2):
            HH(b, s, 0.32 if s % 4 == 0 else 0.2)
add(padb, pad([55, 58, 62, 65], BAR), t_of(40, 0))
add(padb, pad([55, 58, 62, 63], BAR), t_of(41, 0))
add(padb, pad([55, 60, 63, 67], BAR), t_of(42, 0))
add(padb, pad([54, 57, 60, 63], BAR), t_of(43, 0))
add(padb, pad([55, 58, 62, 65], BAR), t_of(44, 0))
add(padb, pad([55, 58, 62, 63], BAR), t_of(45, 0))
add(padb, pad([55, 60, 63, 67], BAR), t_of(46, 0))
add(padb, pad([54, 57, 60, 63], BAR * 0.75), t_of(47, 0))
# lead sings the hook melody (legato)
hook_lead = []
for k in range(4):
    steps, notes = HOOK[k]
    row = []
    for j, (s, m) in enumerate(zip(steps, notes)):
        nxt = steps[j + 1] if j + 1 < len(steps) else 16
        row.append((s, nxt - s, m))
    hook_lead.append(row)
lead_line(40, hook_lead, gain=0.9)
# bass returns for bars 44-46: long 808 roots
bass_808(44, 3, [[(0, 16, 31, 0)], [(0, 16, 39, 1)], [(0, 16, 36, 1)]])
for b in (44, 45):
    for s in (0, 4, 8, 12):
        K(b, s, 0.8)
for s in range(0, 16, 2):
    K(46, s, 0.75)
for s in range(0, 12):
    K(47, s, 0.7) if s % 2 == 0 else None
cow_phrase(44, HOOK, [4, 5, 6, 7], vel=2.4, buf=introb)  # filtered tease
for i, s in enumerate(range(0, 16, 2)):
    SN(46, s, 0.18 + 0.03 * i, withclap=False)
for i, s in enumerate(range(0, 12)):
    SN(47, s, 0.35 + 0.05 * i, withclap=False)
add(fxb, noise_riser(BAR * 3.75) * 0.55, t_of(44, 0))
add(fxb, rc[:, -int(BAR / 4 * SR * 1.05):] * 0.75, t_of(48, 0) - BAR / 4 * 1.05)

# HOOK A' (bars 48-63)
CR(48, 1.0)
add(fxb, impact() * 0.7, t_of(48, 0))
for k in range(16):
    b = 48 + k
    ch, rt = HOOK_PROG[k % 4], HOOK_ROOT[k % 4]
    ep_chords(b, ch, rt, [(0, 10, 1.0), (10, 6, 0.75)], 0.6)
    hook_drums(b, k, fill={7: 'small', 15: 'small'}.get(k), open_hats=(k >= 8))
cow_phrase(48, HOOK, list(range(8)))
cow_phrase(56, HOOK_VAR, list(range(8)))
cow_phrase(56, HOOK_VAR, list(range(8)), vel=0.22, octave=12)
bass_808(48, 16, B808_HOOK, first_glide=False)
lead_line(56, COUNTER, gain=0.7)
CR(56, 0.8)

# OUTRO (bars 64-69)
CR(64, 0.6)
outro_prog = [(GM9, 43), (EBM7, 51), (CM9, 48), (D7B9, 50)]
for k in range(4):
    b = 64 + k
    ch, rt = outro_prog[k]
    ep_chords(b, ch, rt, [(0, 10, 1.0), (10, 6, 0.75)], 0.6, buf=introb)
    for s in range(0, 16, 2):
        HH(b, s, (0.5 if s % 4 == 0 else 0.33) * (1 - k * 0.18))
    SN(b, 12, 0.5 * (1 - k * 0.2), withclap=True)
cow_phrase(64, HOOK, [0, 1, 2, 3], vel=2.6, buf=introb)
bass_808(64, 4, [[(0, 12, 31, 0)], [(0, 12, 39, 1)], [(0, 12, 36, 1)], [(0, 12, 38, 1)]])
K(64, 0, 0.9)
K(66, 0, 0.7)
ep_chords(68, CM9, 48, [(0, 16, 0.9)], 0.6, buf=introb)
ep_chords(69, GM9 + [74], 43, [(0, 16, 0.95)], 0.6, buf=introb)
add(padb, pad([55, 58, 62, 63], BAR), t_of(68, 0), gain=0.8)
add(padb, pad([55, 58, 62, 65, 69], BAR * 1.2), t_of(69, 0), gain=0.8)
add(fxb, np.vstack([crackle(BAR * 6 + TAIL)] * 2) * 0.12, t_of(64, 0))

# ----------------------------------------------------------- automation
N = TOTAL
tt = np.arange(N) / SR
fc = np.full(N, 18000.0)
# intro: lowpass sweep 350 Hz -> open over bars 0-7.75
a, b_ = seg(0, 7.75)
x = np.linspace(0, 1, b_ - a)
fc[a:b_] = 350 * (16000 / 350) ** (x ** 1.6)
# break tease (44-48): 600 -> open
a, b_ = seg(44, 47.75)
x = np.linspace(0, 1, b_ - a)
fc[a:b_] = 600 * (14000 / 600) ** (x ** 1.4)
# outro (64-70): open -> 500
a, b_ = seg(64, 70)
x = np.linspace(0, 1, b_ - a)
fc[a:b_] = 16000 * (450 / 16000) ** (x ** 0.8)
fc[b_:] = 450
introb = sweep_filter(introb, fc, 'low', 256)

# ducking from kick (sidechain feel)
duck = np.ones(N)
for t, v in kick_times:
    i = int(t * SR)
    L = int(0.32 * SR)
    seg_t = np.arange(L) / SR
    g = 1 - v * (1 - np.exp(-seg_t / 0.10)) * 0 - v * np.exp(-seg_t / 0.09)
    g = np.minimum(g, 1)
    e = min(N, i + L)
    duck[i:e] = np.minimum(duck[i:e], g[:e - i])
duck = sos_filt(duck, 'lowpass', 300, 1)
duck_808 = 1 - (1 - duck) * 0.45
duck_mus = 1 - (1 - duck) * 0.35


def pb(board, x):
    return board(x.astype(np.float32), SR).astype(np.float64)


# per-bus processing
kickb = pb(Pedalboard([PeakFilter(60, 2.0, 0.8), PeakFilter(3200, 2.0, 1.0)]), kickb)
snareb = pb(Pedalboard([HighpassFilter(120), PeakFilter(220, 1.5, 1.2), HighShelfFilter(8000, 1.5),
                       Compressor(-24, 4, 0.5, 70)]), snareb)
clapb = pb(Pedalboard([HighpassFilter(300), Compressor(-24, 4, 0.5, 70)]), clapb)
hatb = pb(Pedalboard([HighpassFilter(5000), HighShelfFilter(12000, 1.5), Compressor(-26, 3, 0.5, 40)]), hatb)
crashb = pb(Pedalboard([HighpassFilter(3000)]), crashb)
bassb = bassb * duck_808
bassb = pb(Pedalboard([HighpassFilter(28), Compressor(-12, 3, 5, 120)]), bassb)
cowb = pb(Pedalboard([HighpassFilter(350), PeakFilter(1800, 1.5, 1.0), LowpassFilter(12000),
                     Compressor(-22, 3, 1.0, 90)]), cowb)
epb = pb(Pedalboard([HighpassFilter(140), LowpassFilter(6500), Chorus(0.6, 0.25, 7, 0.15, 0.35),
                     LowShelfFilter(300, -2.0)]), epb)
leadb = pb(Pedalboard([HighpassFilter(250), Chorus(0.9, 0.2, 6, 0.1, 0.25),
                       Delay(BEAT * 0.75, 0.28, 0.18)]), leadb)
clavb = pb(Pedalboard([HighpassFilter(400), PeakFilter(2500, 1.0, 2.0)]), clavb)
padb = pb(Pedalboard([HighpassFilter(180), LowpassFilter(5000)]), padb)
introb = pb(Pedalboard([HighpassFilter(140), Chorus(0.6, 0.25, 7, 0.15, 0.3)]), introb)
fxb = pb(Pedalboard([HighpassFilter(30)]), fxb)

# rough gains (linear)
G = dict(kick=0.52, snare=0.33, clap=0.33, hat=1.0, crash=0.27, bass=0.70, cow=0.84,
         ep=0.23, lead=0.23, clav=0.22, pad=0.19, fx=0.22, intro=0.24)
stems = dict(kick=kickb, snare=snareb, clap=clapb, hat=hatb, crash=crashb, bass=bassb, cow=cowb,
             ep=epb * duck_mus, lead=leadb, clav=clavb * duck_mus, pad=padb * duck_mus, fx=fxb,
             intro=introb)
import pyloudnorm as pyln
_m = pyln.Meter(SR)
# auto loudness balance: (target LUFS, region in bars)
TARGETS = dict(kick=(-14.5, (8, 24)), bass=(-14.5, (8, 24)), snare=(-17.5, (8, 24)),
               clap=(-21.5, (8, 24)), hat=(-23.5, (8, 24)), crash=(-29.0, (8, 24)),
               cow=(-16.0, (8, 24)), ep=(-21.5, (8, 24)), lead=(-17.5, (24, 40)),
               clav=(-24.0, (24, 40)), pad=(-26.0, (40, 48)))
for k in stems:
    if k in TARGETS:
        tgt, (b0, b1) = TARGETS[k]
        a_, b2 = seg(b0, b1)
        l = _m.integrated_loudness(stems[k][:, a_:b2].T)
        g = 10 ** ((tgt - l) / 20)
        G[k] = g
        print(f"  {k:6s} {l:6.1f} LUFS -> gain {20*np.log10(g):+5.1f} dB")
    stems[k] = stems[k] * G[k]
# intro bus (filtered EP + cowbell) follows the EP level
G['intro'] = G['ep'] * 1.05
stems['intro'] = stems['intro'] / 0.25 * G['intro'] if False else stems['intro']

# reverb send
sends = dict(snare=0.18, clap=0.25, cow=0.28, ep=0.22, lead=0.38, clav=0.2, pad=0.35, intro=0.3,
             hat=0.06, crash=0.1)
send = sum(stems[k] * v for k, v in sends.items())
pre = int(0.022 * SR)
send = np.pad(send, ((0, 0), (pre, 0)))[:, :N]
verb = pb(Pedalboard([Reverb(room_size=0.62, damping=0.55, wet_level=1.0, dry_level=0.0, width=1.0),
                      HighpassFilter(350), LowpassFilter(9000)]), send)
verb *= duck_mus

mix = sum(stems.values()) + verb * 0.55

# tape stop on the final chord: from bar 69 step 8, over ~1.6 s
ts_start = int(t_of(69, 8) * SR)
ts_len = int(1.6 * SR)
speed = np.ones(N)
x = np.linspace(0, 1, ts_len)
speed[ts_start:ts_start + ts_len] = (1 - x) ** 1.7
speed[ts_start + ts_len:] = 0
pos = np.cumsum(speed) - 1
for c in range(2):
    mix[c] = np.interp(pos, np.arange(N), mix[c])
end_i = ts_start + ts_len
mix[:, end_i - int(0.25 * SR):end_i] *= np.linspace(1, 0, int(0.25 * SR))
mix[:, end_i:] = 0
mix = mix[:, :end_i + int(0.3 * SR)]

# master
master = Pedalboard([
    HighpassFilter(24),
    PeakFilter(cutoff_frequency_hz=350, gain_db=-1.2, q=1.0),
    HighShelfFilter(7500, 2.2),
    LowpassFilter(18000),
    Compressor(threshold_db=-16, ratio=2.0, attack_ms=15, release_ms=180),
])
mix = pb(master, mix)
from scipy.ndimage import minimum_filter1d, uniform_filter1d
import pyloudnorm as pyln
meter = pyln.Meter(SR)


def limiter(x, ceiling=0.85, hold=0.04):
    up = np.stack([signal.resample_poly(x[c], 4, 1) for c in range(2)])
    a = np.abs(up).max(axis=0).reshape(-1, 4).max(axis=1)[:x.shape[1]]
    del up
    g = np.minimum(1.0, ceiling / np.maximum(a, 1e-9))
    R = int(hold * SR)
    gm = minimum_filter1d(g, 2 * R + 1)
    gs = uniform_filter1d(gm, R)
    gs = np.minimum(gs, g)
    return x * gs, gs


lufs = meter.integrated_loudness(mix.T)
target = -11.3
mix = mix * 10 ** ((target - lufs) / 20)
mix, gr = limiter(mix)
print("LUFS before:", round(lufs, 2), "after:", round(meter.integrated_loudness(mix.T), 2),
      "peak", np.max(np.abs(mix)), "max GR dB", round(20 * np.log10(gr.min()), 2),
      "pct time GR>1dB", round(100 * np.mean(gr < 10 ** (-1 / 20)), 2),
      "pct GR>3dB", round(100 * np.mean(gr < 10 ** (-3 / 20)), 2))
np.save('gr.npy', gr[::441])
sf.write(OUT, mix.T.astype(np.float32), SR, subtype='PCM_24')
if STEMDIR:
    for k, v in stems.items():
        sf.write(f"{STEMDIR}/{k}.wav", v.T.astype(np.float32), SR, subtype='FLOAT')
print("wrote", OUT, mix.shape[1] / SR, "s")
