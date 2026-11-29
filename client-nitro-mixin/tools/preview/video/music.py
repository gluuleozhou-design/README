"""An ambient cinematic bed for the Wraith film: a dark pad on i-VI-III-VII, a soft pulse, a bell
arpeggio, risers into each section and a low boom on each cut. Stereo float at 48 kHz."""
import sys
import numpy as np
sys.path.insert(0, '/home/claude/sounds3')
import dsp
from dsp import SR, n, T, lp, hp, reverb, stereo, place

BPM = 84.0
BEAT = 60.0 / BPM
BAR = BEAT * 4
# D minor: Dm, Bb, F, C  (root midi notes) - two bars each
PROG = [(50, 'm'), (46, 'M'), (53, 'M'), (48, 'M')]


def mtof(m):
    return 440.0 * 2 ** ((m - 69) / 12)


def chord(root, kind):
    third = 3 if kind == 'm' else 4
    return [root - 12, root, root + 7, root + 12 + third, root + 19]


def pad_note(f, sec, seed):
    g = np.random.default_rng(seed)
    t = T(sec)
    out = np.zeros(len(t))
    for det in (-0.07, 0.0, 0.06):
        ff = f * 2 ** (det / 12) * (1 + 0.0025 * np.sin(2 * np.pi * (0.13 + g.random() * 0.1) * t))
        out += dsp.osc(ff, sec, 'saw', phase=g.random() * 6.28)
    return out / 3


def pad(dur, bright):
    """bright: function time -> 0..1 opening the filter."""
    out = np.zeros((2, n(dur) + n(4)))
    seg = BAR * 2
    k = 0
    t = 0.0
    while t < dur:
        root, kind = PROG[k % 4]
        sec = seg + 1.6
        env = np.clip(T(sec) / 1.4, 0, 1) * np.clip((sec - T(sec)) / 1.6, 0, 1)
        voice = np.zeros(n(sec))
        for i, m in enumerate(chord(root, kind)):
            voice += pad_note(mtof(m), sec, k * 10 + i) * (0.9 if i else 1.2)
        b = bright(t + seg / 2)
        voice = lp(voice, 380 + 1700 * b, 2) * env
        place(out, stereo(voice, (k % 2 - 0.5) * 0.25, 2.0), t)
        t += seg
        k += 1
    return out[:, :n(dur)]


def bell(f, sec=1.6):
    t = T(sec)
    x = (np.sin(2 * np.pi * f * t) + 0.35 * np.sin(2 * np.pi * f * 2.01 * t) * np.exp(-t / 0.25)
         + 0.18 * np.sin(2 * np.pi * f * 3.0 * t) * np.exp(-t / 0.12))
    return x * np.exp(-t / 0.55) * np.clip(t / 0.004, 0, 1)


def arp(dur, level):
    out = np.zeros((2, n(dur) + n(3)))
    step = BEAT / 2
    i = 0
    t = 0.0
    pattern = [0, 2, 3, 4, 3, 2, 1, 2]
    while t < dur:
        lv = level(t)
        if lv > 0.01:
            root, kind = PROG[int(t / (BAR * 2)) % 4]
            notes = [root + 12, root + 12 + (3 if kind == 'm' else 4), root + 19, root + 24, root + 24 + (3 if kind == 'm' else 4)]
            m = notes[pattern[i % 8]]
            x = bell(mtof(m)) * lv * (0.9 if i % 2 == 0 else 0.6)
            place(out, stereo(x, 0.35 * np.sin(i * 0.9), 1.0), t)
        t += step
        i += 1
    return dsp.echo(out, [(BEAT * 0.75, 0.35, 3000), (BEAT * 1.5, 0.2, 2200)])[:, :n(dur)]


def pulse(dur, level):
    out = np.zeros(n(dur) + n(2))
    t = 0.0
    while t < dur:
        lv = level(t)
        if lv > 0.01:
            sec = 0.7
            f = dsp.glide(95, 42, sec, tau=0.05)
            x = dsp.osc(f, sec) * dsp.expenv(sec, 0.002, 0.18) * lv
            place(out, x, t)
            place(out, x * 0.45, t + BEAT * 0.5)  # heartbeat double
        t += BEAT * 2
    return stereo(lp(out, 400)[:n(dur)])


def boom(sec=3.5):
    t = T(sec)
    f = dsp.glide(70, 30, sec, tau=0.35)
    body = dsp.osc(f, sec) * dsp.expenv(sec, 0.003, 0.9)
    air = lp(dsp.noise(sec, 'pink'), 900) * dsp.expenv(sec, 0.002, 0.35) * 0.5
    return reverb(stereo(body + air, 0, 2.0), wet=0.35, rt=2.6)


def riser(sec=1.6):
    t = T(sec)
    x = dsp.noise(sec, 'white')
    x = dsp.sweep(x, 300, 6000, 'bp', 0.8)
    env = (t / sec) ** 2.2
    tone = dsp.osc(dsp.glide(110, 440, sec), sec, 'tri') * 0.25
    return reverb(stereo((x * 0.5 + tone) * env, 0, 2.0), wet=0.25, rt=1.8)


def bed(dur, cuts, quiet=()):
    """cuts: times of section cuts (boom, riser before). quiet: (t0, t1) spans with the beat pulled back."""
    def inq(t):
        return any(a <= t < b for a, b in quiet)
    bright = lambda t: min(1.0, 0.2 + t / 60)
    lv_arp = lambda t: 0.0 if t < 9 or inq(t) else 0.11
    lv_pulse = lambda t: 0.0 if t < 7 or inq(t) else 0.5
    out = pad(dur, bright) * 0.16
    out += arp(dur, lv_arp)
    out += pulse(dur, lv_pulse)
    for c in cuts:
        b = boom()
        place(out, b * 0.42, c)
        r = riser()
        place(out, r * 0.2, c - r.shape[1] / SR)
    # fade in/out
    fi, fo = n(2.0), n(4.0)
    out[:, :fi] *= np.linspace(0, 1, fi)
    out[:, -fo:] *= np.linspace(1, 0, fo)
    return out[:, :n(dur)]


if __name__ == '__main__':
    from snd import save
    x = bed(40, [7, 20, 33])
    save('/tmp/music-test.wav', x / max(1e-9, np.max(np.abs(x))) * 0.8)
