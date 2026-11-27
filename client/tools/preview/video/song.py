"""'Bloom' - the Wraith 1.7 showcase track. Original, synthesized from scratch with numpy.

128 BPM, F minor, i-VI-III-VII (Fm Db Ab Eb). 50 bars (93.75 s):
  0-3   intro: pad, sub, filtered arp opening up
  4-6   the motto: an impact on each bar (BLOOM. STRIKE. REIGN.)
  7     build: snare roll, riser, a beat of silence
  8-23  drop A: four on the floor, pumping supersaws, offbeat bass, the hook
  24-27 break: drums out, the hook on a soft bell, chords filtered
  28-29 build
  30-45 drop B: the hook an octave up, a 16th arp on top
  46-49 outro: the last impact, chords ringing out, a final bell

usage: python3 song.py out.wav
"""
import sys
import numpy as np
import scipy.signal as ss

SR = 48000
BPM = 128.0
BEAT = 60.0 / BPM
BAR = BEAT * 4
BARS = 50
LEN = BARS * BAR + 3.0
N = int(LEN * SR)
rng = np.random.default_rng(1707)


def smp(sec):
    return int(round(sec * SR))


def at_bar(b, beat=0.0):
    return (b * 4 + beat) * BEAT


def mtof(m):
    return 440.0 * 2 ** ((m - 69) / 12)


def blep(t, dt):
    """PolyBLEP residual, vectorized (t phase in [0,1), dt phase step)."""
    r = np.zeros_like(t)
    m = t < dt
    x = t[m] / dt[m] if np.ndim(dt) else t[m] / dt
    r[m] = x + x - x * x - 1
    m2 = t > 1 - dt
    x = (t[m2] - 1) / (dt[m2] if np.ndim(dt) else dt)
    r[m2] = x * x + x + x + 1
    return r


def saw(f, n, phase=0.0):
    dt = np.full(n, f / SR) if np.isscalar(f) else np.asarray(f) / SR
    t = (phase + np.cumsum(dt)) % 1.0
    return 2 * t - 1 - blep(t, dt)


def sine(f, n, phase=0.0):
    dt = np.full(n, f / SR) if np.isscalar(f) else np.asarray(f) / SR
    return np.sin(2 * np.pi * (phase + np.cumsum(dt)))


def lp(x, f, order=2):
    return ss.sosfilt(ss.butter(order, min(f, SR * 0.45), 'low', fs=SR, output='sos'), x, axis=-1)


def hp(x, f, order=2):
    return ss.sosfilt(ss.butter(order, max(f, 10), 'high', fs=SR, output='sos'), x, axis=-1)


def bp(x, lo, hi, order=2):
    return ss.sosfilt(ss.butter(order, [lo, min(hi, SR * 0.45)], 'band', fs=SR, output='sos'), x, axis=-1)


def lp_sweep(x, f0, f1, block=256, q=0.9):
    """A resonant-ish low-pass moving from f0 to f1 (log), block by block, state carried over."""
    out = np.zeros_like(x)
    zi = None
    n = len(x)
    for i in range(0, n, block):
        fr = f0 * (f1 / f0) ** min(1.0, (i + block / 2) / n)
        b, a = ss.iirfilter(2, min(fr, SR * 0.45), btype='low', ftype='butter', fs=SR)
        sos = ss.tf2sos(b, a)
        if zi is None:
            zi = np.zeros((sos.shape[0], 2))
        out[i:i + block], zi = ss.sosfilt(sos, x[i:i + block], zi=zi)
    return out


def env_adsr(n, a, d, s, r, gate):
    """gate = seconds the note is held."""
    t = np.arange(n) / SR
    e = np.where(t < a, t / max(a, 1e-5), s + (1 - s) * np.exp(-(t - a) / max(d, 1e-5)))
    rel = t > gate
    e[rel] = e[smp(gate) - 1 if smp(gate) > 0 else 0] * np.exp(-(t[rel] - gate) / max(r, 1e-5))
    return e


def add(bus, x, t):
    i = smp(t)
    if i >= bus.shape[-1]:
        return
    j = min(bus.shape[-1], i + x.shape[-1])
    bus[..., i:j] += x[..., :j - i]


def stereo(x, width=0.0, pan=0.0, delay_ms=0.0):
    """Mono to stereo: pan, and width as a delayed side signal (wide without phasey mono)."""
    l, r = x.copy(), x.copy()
    if width > 0:
        d = smp((delay_ms or 11.0) / 1000.0)
        side = np.concatenate([np.zeros(d), x[:-d]]) * 0.35 * width
        l, r = x + side, x - side
    gl, gr = np.cos((pan + 1) * np.pi / 4), np.sin((pan + 1) * np.pi / 4)
    return np.stack([l * gl * 1.414, r * gr * 1.414])


def reverb(st, wet=0.25, rt=2.2, damp=5000, pre=0.02, seed=5):
    n = smp(rt * 1.2)
    g = np.random.default_rng(seed)
    t = np.arange(n) / SR
    ir = g.standard_normal((2, n)) * np.exp(-t * 6.9 / rt)
    ir = lp(ir, damp)
    ir[:, :smp(pre)] = 0
    ir /= np.sqrt((ir ** 2).sum(axis=1, keepdims=True)) + 1e-9
    wetsig = np.stack([ss.fftconvolve(st[0], ir[0])[:st.shape[1]], ss.fftconvolve(st[1], ir[1])[:st.shape[1]]])
    return st * (1 - wet * 0.5) + wetsig * wet


def delay(st, sec, fb=0.35, wet=0.3, pingpong=True, damp=4000):
    out = st.copy()
    d = smp(sec)
    tap = st.copy()
    for k in range(1, 7):
        tap = lp(tap, damp) * fb if k > 1 else lp(tap, damp) * 1.0
        sh = np.zeros_like(st)
        if pingpong and k % 2 == 1:
            sh[0, d * k:] = tap[1, :st.shape[1] - d * k]
            sh[1, d * k:] = tap[0, :st.shape[1] - d * k]
        else:
            sh[:, d * k:] = tap[:, :st.shape[1] - d * k]
        out += sh * wet * (fb ** (k - 1))
    return out


# ------------------------------------------------------------------ harmony

F, Gb, G, Ab, A, Bb, B, C, Db, D, Eb, E = range(12)
# chords per bar (loop of 4): Fm, Db, Ab, Eb  (voicings in MIDI)
CHORDS = [
    [53, 56, 60, 65],   # F3 Ab3 C4 F4
    [49, 56, 61, 65],   # Db3 Ab3 Db4 F4
    [48, 56, 60, 63],   # C3(Ab/C) Ab3 C4 Eb4  -> Ab major, 1st inversion
    [51, 55, 58, 63],   # Eb3 G3 Bb3 Eb4
]
ROOTS = [29, 25, 32, 27]  # F1 Db1 Ab1 Eb1


def chord(bar):
    return CHORDS[bar % 4]


def root(bar):
    return ROOTS[bar % 4]


# the hook: (start in 8ths within the 4-bar phrase, length in 8ths, MIDI)
HOOK = [
    (0, 1, 72), (2, 1, 72), (3, 1, 68), (5, 1, 72), (6, 2, 75),
    (8, 1, 73), (10, 1, 72), (11, 1, 68), (13, 1, 65), (14, 2, 68),
    (16, 1, 72), (18, 1, 72), (19, 1, 68), (21, 1, 72), (22, 2, 75),
    (24, 1, 77), (26, 1, 75), (27, 1, 73), (29, 1, 72), (30, 2, 70),
]

# ------------------------------------------------------------------ instruments


def kick(gain=1.0):
    d = 0.45
    n = smp(d)
    t = np.arange(n) / SR
    f = 46 + 140 * np.exp(-t / 0.032)
    body = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t / 0.15)
    click = hp(rng.standard_normal(n), 3000) * np.exp(-t / 0.003) * 0.25
    x = np.tanh((body + click) * 1.6) * gain
    return x


def clap(gain=1.0):
    d = 0.4
    n = smp(d)
    t = np.arange(n) / SR
    nz = bp(rng.standard_normal(n), 900, 7000)
    e = np.zeros(n)
    for k, off in enumerate((0, 0.009, 0.018, 0.027)):
        i = smp(off)
        e[i:] += np.exp(-(t[i:] - off) / (0.006 if k < 3 else 0.09)) * (0.7 if k < 3 else 1.0)
    tone = np.sin(2 * np.pi * 190 * t) * np.exp(-t / 0.05) * 0.35
    return (nz * e * 0.6 + tone) * gain


def hat(open_=False, gain=1.0):
    d = 0.25 if open_ else 0.06
    n = smp(d)
    t = np.arange(n) / SR
    x = hp(rng.standard_normal(n), 7500, order=4) * np.exp(-t / (0.08 if open_ else 0.014))
    return x * gain


def crash(gain=1.0):
    d = 2.6
    n = smp(d)
    t = np.arange(n) / SR
    x = hp(rng.standard_normal(n), 4500, order=2) * np.exp(-t / 0.9) * (1 - np.exp(-t / 0.002))
    return x * gain * 0.5


def impact(gain=1.0):
    """The motto hits and drops: a falling sub, a burst of air, a long tail."""
    d = 3.0
    n = smp(d)
    t = np.arange(n) / SR
    sub = np.sin(2 * np.pi * np.cumsum(38 + 70 * np.exp(-t / 0.08)) / SR) * np.exp(-t / 0.9)
    air = lp(rng.standard_normal(n), 2200) * np.exp(-t / 0.35) * 0.45
    boom = np.tanh(sub * 1.8) * 0.9 + air
    return boom * gain


def riser(sec, gain=1.0):
    n = smp(sec)
    t = np.arange(n) / SR
    nz = rng.standard_normal(n)
    x = np.zeros(n)
    block = 512
    zi = None
    for i in range(0, n, block):
        fr = 300 * (9000 / 300) ** ((i / n) ** 1.6)
        sos = ss.butter(2, [fr * 0.7, min(fr * 1.4, SR * 0.45)], 'band', fs=SR, output='sos')
        if zi is None:
            zi = np.zeros((sos.shape[0], 2))
        x[i:i + block], zi = ss.sosfilt(sos, nz[i:i + block], zi=zi)
    tone = saw(220 * 2 ** (2 * (t / sec) ** 2), n) * 0.12
    e = (t / sec) ** 2.2
    return (x * 0.8 + lp(tone, 4000)) * e * gain


def supersaw(notes, sec, cutoff, voices=7, detune=0.18):
    n = smp(sec)
    x = np.zeros(n)
    for m in notes:
        f = mtof(m)
        for v in range(voices):
            dv = (v - (voices - 1) / 2) / ((voices - 1) / 2)
            x += saw(f * 2 ** (dv * detune / 12), n, phase=rng.random()) * (1.0 if v == voices // 2 else 0.6)
    x /= voices * len(notes) * 0.55
    return lp(x, cutoff, order=2) if np.isscalar(cutoff) else lp_sweep(x, cutoff[0], cutoff[1])


def pluck(m, sec, bright=6000, gain=1.0, kind='lead'):
    n = smp(sec + 0.4)
    f = mtof(m)
    t = np.arange(n) / SR
    if kind == 'bell':
        x = (np.sin(2 * np.pi * f * t) + 0.5 * np.sin(2 * np.pi * f * 2.0 * t) * np.exp(-t / 0.25)
             + 0.25 * np.sin(2 * np.pi * f * 3.01 * t) * np.exp(-t / 0.12)) * np.exp(-t / 0.7)
        return x * gain * 0.5
    x = saw(f, n) * 0.5 + saw(f * 1.006, n, 0.3) * 0.5 + np.sign(np.sin(2 * np.pi * f * t)) * 0.18
    x = x * env_adsr(n, 0.004, 0.18, 0.55, 0.09, sec)
    # filter envelope: block-wise
    out = np.zeros(n)
    zi = None
    block = 256
    for i in range(0, n, block):
        tt = i / SR
        fr = 1200 + bright * np.exp(-tt / 0.12)
        sos = ss.butter(2, min(fr, SR * 0.45), 'low', fs=SR, output='sos')
        if zi is None:
            zi = np.zeros((sos.shape[0], 2))
        out[i:i + block], zi = ss.sosfilt(sos, x[i:i + block], zi=zi)
    return out * gain


def bass_note(m, sec, gain=1.0, cutoff=700):
    n = smp(sec)
    f = mtof(m)
    t = np.arange(n) / SR
    body = lp(saw(f, n) * 0.6 + saw(f * 1.004, n, 0.5) * 0.4, cutoff)
    sub = np.sin(2 * np.pi * f * t) * 0.45
    e = np.minimum(1, t / 0.004) * np.minimum(1, (sec - t) / 0.01)
    return np.tanh((body + sub) * 1.3) * e * gain


# ------------------------------------------------------------------ arrangement

GD, GB, GC, GP, GL, GF = 0.85, 0.55, 2.0, 1.6, 2.2, 0.8


def song():
    drums = np.zeros((2, N))
    bass = np.zeros((2, N))
    chords = np.zeros((2, N))
    lead = np.zeros((2, N))
    fx = np.zeros((2, N))
    pad = np.zeros((2, N))
    kicks = []  # kick times (for the sidechain)

    def drop(b):
        return 8 <= b <= 23 or 30 <= b <= 45

    for b in range(BARS):
        t0 = at_bar(b)
        ch = chord(b)
        # ---- pads / chords
        if b <= 7 or 24 <= b <= 29 or b >= 46:
            if b <= 3:
                cut = 900 + 350 * b
            elif b <= 7:
                cut = 1200 + 600 * (b - 4)
            elif b <= 29:
                cut = 700 + 260 * (b - 24)
            else:
                cut = 2600 - 300 * (b - 46)
            x = supersaw([m for m in ch] + [ch[0] - 12], BAR + 0.12, cut, voices=5, detune=0.12) * 0.55
            ii = np.arange(len(x))
            fade = np.minimum(1, ii / smp(0.12 if b > 0 else 1.2)) * np.minimum(1, (len(x) - ii) / smp(0.12))
            add(pad, stereo(x * fade, width=1.0), t0)
        if drop(b):
            cut = (2400, 6800) if b in (8, 30) else 6800
            x = supersaw(ch + [ch[0] + 12], BAR + 0.02, cut, voices=7, detune=0.2) * 0.7
            ii = np.arange(len(x))
            x *= np.minimum(1, ii / smp(0.004)) * np.minimum(1, (len(x) - ii) / smp(0.02))
            add(chords, stereo(x, width=1.0), t0)
        if b >= 46:
            ring = supersaw(chord(46) + [chord(46)[0] + 12], BAR * 4, (6000, 400), voices=7) * 0.6 * np.exp(-np.arange(smp(BAR * 4)) / SR / 2.4)
            if b == 46:
                add(chords, stereo(ring, width=1.0), t0)
        # ---- bass
        if drop(b):
            for e8 in range(8):
                if e8 % 2 == 0:
                    continue  # offbeats pump between the kicks
                add(bass, stereo(bass_note(root(b) + 12, BEAT / 2 - 0.01, 0.75, 900)), t0 + e8 * BEAT / 2)
            add(bass, stereo(bass_note(root(b), BEAT * 0.9, 0.55, 300)), t0)
        elif b <= 7 or 24 <= b <= 29:
            sub = bass_note(root(b), BAR, 0.35 if b < 4 else 0.45, 200)
            add(bass, stereo(sub), t0)
        # ---- drums
        if drop(b):
            for q in range(4):
                add(drums, stereo(kick(1.0)), t0 + q * BEAT)
                kicks.append(t0 + q * BEAT)
                add(drums, stereo(hat(False, 0.55), pan=0.25), t0 + q * BEAT + BEAT / 2)
                if q % 2 == 1:
                    add(drums, stereo(clap(0.75), width=0.6), t0 + q * BEAT)
                for s16 in (1, 3):
                    add(drums, stereo(hat(False, 0.22), pan=-0.3), t0 + q * BEAT + s16 * BEAT / 4)
            if b % 4 == 3:
                add(drums, stereo(hat(True, 0.25), pan=0.3), t0 + 3.5 * BEAT)
            if b in (8, 16, 30, 38):
                add(fx, stereo(crash(0.8), width=1.0), t0)
        if 4 <= b <= 6:  # the motto
            add(fx, stereo(impact(1.0), width=0.4), t0)
            add(fx, reverb(stereo(clap(0.9), width=0.6), 0.6, rt=2.4), t0)
            kicks.append(t0)
        if 24 <= b <= 27:
            for e8 in range(8):
                add(drums, stereo(hat(False, 0.12 + 0.04 * (e8 % 2)), pan=0.2), t0 + e8 * BEAT / 2)
        if b == 7 or b in (28, 29):
            # snare roll: 8ths, then 16ths, then 32nds, rising
            steps = []
            if b == 28:
                steps = [(q * BEAT, 0.35) for q in range(4)]
            else:
                steps = [(i * BEAT / 2, 0.3) for i in range(4)] + [(2 * BEAT + i * BEAT / 4, 0.4) for i in range(4)] + \
                        [(3 * BEAT + i * BEAT / 8, 0.5) for i in range(6)]
            for off, g in steps:
                add(drums, stereo(clap(g * (0.6 + 0.4 * off / BAR)), width=0.5), t0 + off)
            if b in (28, 29):
                for q in range(4):
                    add(drums, stereo(kick(0.8)), t0 + q * BEAT)
                    kicks.append(t0 + q * BEAT)
        if b in (7, 29):
            r = riser(BAR - BEAT * 0.5, 0.55)
            add(fx, stereo(r, width=1.0), t0 - (BAR if b == 29 else 0) * 0)
        if b == 46:
            add(fx, stereo(impact(1.2), width=0.5), t0)
            add(fx, stereo(crash(1.0), width=1.0), t0)
        # ---- lead: the hook
        phrase = b % 4
        if drop(b) or 24 <= b <= 27:
            for st, ln, m in HOOK:
                if st // 8 != phrase:
                    continue
                tt = t0 + (st % 8) * BEAT / 2
                dur = ln * BEAT / 2 * 0.92
                if 24 <= b <= 27:
                    add(lead, stereo(pluck(m + 12, dur, kind='bell', gain=0.14), pan=0.0), tt)
                    continue
                up = 12 if b >= 38 else 0
                add(lead, stereo(pluck(m + up, dur, 5200, 0.42)), tt)
                if b >= 16:
                    add(lead, stereo(pluck(m + up + 12, dur, 4000, 0.16), pan=0.0), tt)
        # ---- arp (intro opening up, drop B on top)
        if b <= 7 or 30 <= b <= 45:
            notes = sorted(ch[1:] + [ch[1] + 12])
            for s16 in range(16):
                if b <= 1 and s16 % 2:
                    continue
                m = notes[s16 % len(notes)] + 12
                g = 0.2 if b <= 7 else 0.1
                br = 1500 + 700 * b if b <= 7 else 5000
                add(lead, stereo(pluck(m, BEAT / 4 * 0.8, br, g), pan=0.5 * np.sin(s16 * 0.8)), t0 + s16 * BEAT / 4)
        if b >= 47 and b == 48:
            add(lead, stereo(pluck(72 + 12, BAR, kind='bell', gain=0.8)), t0)

    # ---- sidechain: duck the bass, chords and pad under every kick
    sc = np.ones(N)
    t = np.arange(smp(BEAT)) / SR
    duck = 1 - 0.85 * np.exp(-t / 0.09) * np.minimum(1, t / 0.002 + 0.2)
    duck = np.minimum(1, duck + np.clip((t - 0.25) / 0.2, 0, 1))
    for kt in kicks:
        i = smp(kt)
        j = min(N, i + len(duck))
        sc[i:j] = np.minimum(sc[i:j], duck[:j - i])
    bass *= sc
    chords *= sc
    pad *= 0.4 + 0.6 * sc

    lead_fx = reverb(delay(lead, BEAT * 0.75, fb=0.32, wet=0.28), 0.22, rt=2.0, damp=6000)
    chords_fx = reverb(chords, 0.18, rt=1.6, damp=7000)
    pad_fx = reverb(pad, 0.35, rt=3.0, damp=4000)
    fx_fx = reverb(fx, 0.25, rt=3.2, damp=3000)
    drums = drums + 0.12 * reverb(drums, 1.0, rt=0.9, damp=6000) - 0.12 * drums
    mix = drums * GD + bass * GB + chords_fx * GC + pad_fx * GP + lead_fx * GL + fx_fx * GF
    # master: gentle glue, then a soft-knee limiter
    global STEMS
    STEMS = dict(drums=drums * GD, bass=bass * GB, chords=chords_fx * GC, pad=pad_fx * GP, lead=lead_fx * GL, fx=fx_fx * GF)
    mix = hp(mix, 25)
    mix = mix + hp(mix, 3500, order=1) * 0.9  # air: lift the top so the saws and hats sparkle
    peak = np.max(np.abs(mix))
    mix = mix / peak * 1.4
    mix = np.tanh(mix) * 0.93
    # fade the very end
    end = smp(BARS * BAR + 2.5)
    mix[:, end:] *= 0
    tail = np.arange(smp(2.5)) / SR
    mix[:, smp(BARS * BAR):end] *= np.exp(-tail / 0.8)
    return mix


if __name__ == '__main__':
    from scipy.io import wavfile
    out = song()
    out = out / (np.max(np.abs(out)) + 1e-9) * 0.97
    wavfile.write(sys.argv[1], SR, (out.T * 32767).astype(np.int16))
    print('written', sys.argv[1], out.shape[1] / SR, 's')
