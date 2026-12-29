"""Instruments for sounds.py: glass bells, a small choir, sub bass, noise and a hall. Everything is mono.

sr is samples per second *as heard*. Sounds the game slows down are written with a lower sr."""
import numpy as np

SR = 48000
G = 48.9994  # G1. Every tone in the pack is a note of G major pentatonic, so sounds blend when they overlap
STEP = {"G": 0, "A": 2, "B": 4, "D": 7, "E": 9}


def hz(note):
    """'D5' -> 587.3"""
    return G * 2 ** (STEP[note[0]] / 12 + int(note[1]) - (2 if note[0] in "DE" else 1))


def band(n, sr, lo, hi, rng, soft=0.35):
    """Noise limited to a frequency band with soft edges."""
    f = np.fft.rfftfreq(n, 1 / sr)
    g = 1 / (1 + (lo / np.maximum(f, 1e-3)) ** (2 / soft)) / (1 + (f / hi) ** (2 / soft))
    x = np.fft.irfft(np.fft.rfft(rng.standard_normal(n)) * g, n)
    return x / np.abs(x).max()


def grains(n, sr, count, spread, f_lo, f_hi, d_lo, d_hi, rng):
    """Shards: many tiny ringing pings, dense at first and thinning out."""
    out = np.zeros(n)
    t = np.arange(n) / sr
    for _ in range(count):
        at = min(rng.exponential(spread), spread * 4)
        i = int(at * sr)
        f = f_lo * (f_hi / f_lo) ** rng.random()
        d = rng.uniform(d_lo, d_hi)
        tt = t[: n - i]
        ping = np.sin(2 * np.pi * f * tt + rng.uniform(0, 6.28)) + 0.5 * np.sin(2 * np.pi * f * 1.53 * tt)
        out[i:] += ping * np.exp(-tt / d) * np.exp(-at / (spread * 1.6)) * rng.uniform(0.5, 1)
    return out / np.abs(out).max()


def bell(n, sr, f, decay, at=0.0):
    """Struck glass, like a celesta: a pure tone whose upper partials fade first, doubled for a slow shimmer."""
    out = np.zeros(n)
    i = int(at * sr)
    t = np.arange(n - i) / sr
    for ratio, amp, life in ((1, 1, 1), (2, 0.34, 0.62), (3.01, 0.15, 0.4), (4.17, 0.08, 0.25), (5.43, 0.05, 0.16)):
        if f * ratio < sr * 0.45:
            for cents in (-2.2, 2.2):
                out[i:] += amp / 2 * np.sin(2 * np.pi * f * ratio * 2 ** (cents / 1200) * t) * np.exp(-t / (decay * life))
    return out * np.concatenate([np.zeros(i), 1 - np.exp(-t / 0.0012)])


def choir(n, sr, notes, attack, decay, rng, voices=4):
    """People singing a soft 'ah': slightly different pitches and vibratos, shaped by the resonances of a mouth."""
    t = np.arange(n) / sr
    out = np.zeros(n)
    formants = ((780, 130, 1.0), (1180, 150, 0.5), (2850, 260, 0.13), (3800, 330, 0.07))
    for f in notes:
        for _ in range(voices):
            wobble = 9 * np.sin(2 * np.pi * rng.uniform(4.6, 5.8) * t + rng.uniform(0, 6.28)) * np.minimum(t / 0.25, 1)
            phase = 2 * np.pi * np.cumsum(f * 2 ** ((rng.normal(0, 5) + wobble) / 1200)) / sr
            for k in range(1, int(min(6500, sr * 0.45) / f) + 1):
                mouth = 0.16 + sum(a / (1 + ((k * f - c) / w) ** 2) for c, w, a in formants)
                out += mouth / k ** 1.15 * np.sin(k * phase + rng.uniform(0, 6.28))
    out *= (1 - np.exp(-t / attack)) * np.exp(-t / decay)
    return out / np.abs(out).max()


def sub(n, sr, start, end, glide, attack, decay):
    """A round low tone that falls from one pitch to another."""
    t = np.arange(n) / sr
    f = end + (start - end) * np.exp(-t / glide)
    return np.sin(2 * np.pi * np.cumsum(f) / sr) * (1 - np.exp(-t / attack)) * np.exp(-t / decay)


def hall(x, sr, seconds, rng, bright=0.6):
    """Reverb: the sound smeared over a dense, quickly fading echo whose highs and lows die away sooner."""
    n = int(seconds * sr)
    t = np.arange(n) / sr
    echo = np.zeros(n)
    for lo, hi, life in ((120, 400, 0.6), (400, 1200, 0.9), (1200, 3600, 1.0), (3600, 9000, bright), (9000, 16000, bright / 2)):
        if lo < sr * 0.45:
            echo += band(n, sr, lo, min(hi, sr * 0.47), rng) * np.exp(-6.9 * t / (seconds * life))
    echo *= 1 - np.exp(-t / 0.009)
    echo /= np.sqrt((echo ** 2).sum())
    size = 1 << (len(x) + n).bit_length()
    return np.fft.irfft(np.fft.rfft(x, size) * np.fft.rfft(echo, size), size)[: len(x)]


def highpass(x, sr, f0):
    f = np.fft.rfftfreq(len(x), 1 / sr)
    return np.fft.irfft(np.fft.rfft(x) * (f / f0) ** 2 / np.sqrt(1 + (f / f0) ** 4), len(x))


def stretch(x, speed):
    """Play at another speed: slower is deeper. Resampled exactly, so the high crackle is not dulled."""
    pad = 2048
    x = np.concatenate([np.zeros(pad), x, np.zeros(pad)])
    n, m = len(x), round(len(x) / speed)
    y = np.fft.irfft(np.fft.rfft(x), m) * m / n
    start = round(pad / speed)
    return y[start:start + round((n - 2 * pad) / speed)]


def master(x, drive=1.0, peak=0.93, fade=0.25):
    """Rounds off the peaks, removes any offset and fades the end to silence."""
    x = np.tanh(x * drive)
    n = int(fade * len(x))
    x[-n:] *= np.cos(np.linspace(0, np.pi / 2, n)) ** 2
    return x * peak / np.abs(x).max()


def loudness(x, sr=SR):
    """How loud the loudest 50 ms are to the ear, in dB (A-weighted, with some of the bass kept)."""
    f = np.fft.rfftfreq(len(x), 1 / sr) ** 2
    a = 1.26 * 12194 ** 2 * f ** 2 / ((f + 20.6 ** 2) * np.sqrt((f + 107.7 ** 2) * (f + 737.9 ** 2)) * (f + 12194 ** 2))
    y = np.fft.irfft(np.fft.rfft(x) * (0.35 + 0.65 * a), len(x)) ** 2
    n = int(0.05 * sr)
    total = np.cumsum(np.concatenate([[0], y]))
    return 10 * np.log10((total[n:] - total[:-n]).max() / n + 1e-12)


def limit(x, ceiling, ms=4):
    """Turns the level down smoothly around peaks. Unlike clipping, this keeps chords clean."""
    w = int(SR * ms / 1000) | 1
    padded = np.pad(np.abs(x), w // 2, mode="edge")
    peaks = np.lib.stride_tricks.sliding_window_view(padded, w).max(1)
    gain = np.minimum(1, ceiling / np.maximum(peaks, 1e-9))
    shape = np.hanning(w + 2)[1:-1]
    gain = np.convolve(np.pad(gain, w // 2, mode="edge"), shape / shape.sum(), "valid")
    return np.clip(x * gain, -ceiling, ceiling)


def finish(x, loud, fade=0.3, sr=SR, peak=0.93):
    """Final step of every sound: no rumble below hearing, a smooth end, and a set loudness as heard."""
    x = highpass(x, sr, 22)
    ramp = int(0.0008 * sr)
    x[:ramp] *= np.linspace(0, 1, ramp)
    n = int(fade * len(x))
    x[-n:] *= np.cos(np.linspace(0, np.pi / 2, n)) ** 2
    for _ in range(4):
        x = limit(x * 10 ** ((loud - loudness(x, sr)) / 20), peak)
    return x
