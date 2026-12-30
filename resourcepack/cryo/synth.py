"""Tools for sounds.py: noise, sub bass, a hall, punch and loudness. Everything is mono."""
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


def punch(x, amount, fast=0.002, slow=0.05):
    """Transient shaper: lifts the attack out of the sound without changing its color."""
    def level(seconds):
        w = np.hanning(int(seconds * SR) | 1)
        return np.sqrt(np.convolve(x ** 2, w / w.sum(), "same") + 1e-9)

    return x * np.clip(level(fast) / level(slow), 0.4, 2.5) ** amount


# Fourier transforms are many times faster for lengths made of small factors
FAST = np.array(sorted(n for a in range(22) for b in range(14) for c in range(10) for d in range(8)
                       if 1000 < (n := 2 ** a * 3 ** b * 5 ** c * 7 ** d) < 2 ** 22))


def _filter(x, sr, curve):
    n = int(FAST[np.searchsorted(FAST, len(x) + 2000)])
    return np.fft.irfft(np.fft.rfft(x, n) * curve(np.fft.rfftfreq(n, 1 / sr)), n)[:len(x)]


def lowpass(x, sr, f0):
    return _filter(x, sr, lambda f: 1 / np.sqrt(1 + (f / f0) ** 4))


def highpass(x, sr, f0):
    return _filter(x, sr, lambda f: (f / f0) ** 2 / np.sqrt(1 + (f / f0) ** 4))


def stretch(x, speed):
    """Play at another speed: slower is deeper. Resampled exactly, so the high crackle is not dulled."""
    pad = 2048
    first = np.searchsorted(FAST, len(x) + 2 * pad)
    sizes = FAST[first:first + 160]
    outs = FAST[np.clip(np.searchsorted((FAST[1:] + FAST[:-1]) / 2, sizes / speed), 0, len(FAST) - 1)]
    best = np.abs(outs / sizes * speed - 1).argmin()  # the pair of fast lengths closest to the wanted speed
    n, m = int(sizes[best]), int(outs[best])
    y = np.fft.irfft(np.fft.rfft(np.concatenate([np.zeros(pad), x, np.zeros(n - pad - len(x))])), m) * m / n
    start = round(pad * m / n)
    return y[start:start + round(len(x) / speed)]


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
