"""An icy synthesized thump for explosions, and a deeper, punchier take on the vanilla totem pop."""
import subprocess

import numpy as np

from .vanilla import VERSIONS, Vanilla

SR = 48000
DEEPER = 0.88  # blast speed on top of that: the first version of the sound, about two semitones down
GAME_PITCH = 0.7  # the game plays explosions at about this speed, so they are written pre-sped-up


def _band(n, sr, lo, hi, rng, soft=0.35):
    """Noise limited to a frequency band with soft edges."""
    f = np.fft.rfftfreq(n, 1 / sr)
    g = 1 / (1 + (lo / np.maximum(f, 1e-3)) ** (2 / soft)) / (1 + (f / hi) ** (2 / soft))
    x = np.fft.irfft(np.fft.rfft(rng.standard_normal(n)) * g, n)
    return x / np.abs(x).max()


def _grains(n, sr, count, spread, f_lo, f_hi, d_lo, d_hi, rng):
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


def _master(x, drive, peak, fade):
    x = np.tanh(x * drive)
    n = int(fade * len(x))
    x[-n:] *= np.cos(np.linspace(0, np.pi / 2, n)) ** 2
    return x * peak / np.abs(x).max()


def stretch(x, speed):
    """Play at another speed: slower is deeper. Resampled exactly, so the high crackle is not dulled."""
    pad = 2048
    x = np.concatenate([np.zeros(pad), x, np.zeros(pad)])
    n, m = len(x), round(len(x) / speed)
    y = np.fft.irfft(np.fft.rfft(x), m) * m / n
    start = round(pad / speed)
    return y[start:start + round((n - 2 * pad) / speed)]


def explosion(seed=0):
    rng = np.random.default_rng(100 + seed)
    sr = SR * GAME_PITCH  # samples per second as heard in game
    n = int(0.52 * sr)
    t = np.arange(n) / sr
    k = (1.0, 0.94, 1.07, 0.98)[seed % 4]

    f = k * (47 + 150 * np.exp(-t / 0.024))
    phase = 2 * np.pi * np.cumsum(f) / sr
    thump = np.tanh(2.4 * np.sin(phase + 0.9)) * np.exp(-t / 0.085)
    knock = np.sin(2 * phase) * np.exp(-t / 0.035)
    body = _band(n, sr, 160, 850, rng) * np.exp(-t / 0.036)
    click = _band(n, sr, 1500, 12000, rng) * np.exp(-t / 0.0035)
    frost = _band(n, sr, 3800, 12500, rng) * np.exp(-t / 0.024)
    shards = _grains(n, sr, 20, 0.028, 2300 * k, 7600 * k, 0.004, 0.018, rng)
    ring = sum(a * np.sin(2 * np.pi * hz * k * t) * np.exp(-t / d)
               for hz, a, d in ((2637, 1, 0.075), (3951, 0.6, 0.055), (5274, 0.4, 0.04)))
    air = _band(n, sr, 60, 420, rng) * np.exp(-t / 0.085) * (1 - np.exp(-t / 0.012))

    x = (0.78 * thump + 0.35 * knock + 0.6 * body + 0.9 * click + 0.7 * frost + 0.95 * shards + 0.1 * ring
         + 0.2 * air)
    x = stretch(_master(x, 1.25, 1.0, 0.25), DEEPER)
    return x * 0.93 / np.abs(x).max()


POP_PITCH = 0.78  # about four semitones below vanilla


def vanilla_pop():
    ogg = Vanilla(VERSIONS[0]).sound("item/totem/use_totem")
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", "-", "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"],
                         input=ogg, capture_output=True, check=True).stdout
    return np.frombuffer(raw, "<f4").astype(float)


def pop():
    """The vanilla totem, deeper, with a solid punch on the front and a tail that gets out of the way."""
    rng = np.random.default_rng(7)
    n = int(2.2 * SR)
    t = np.arange(n) / SR
    body = stretch(vanilla_pop(), POP_PITCH)[:n]
    # Take the edge off the hiss
    f = np.fft.rfftfreq(n, 1 / SR)
    body = np.fft.irfft(np.fft.rfft(body) / np.sqrt(1 + (f / 5200) ** 4), n)
    body *= 0.62 + 0.38 * np.exp(-t / 0.5)
    body *= np.where(t < 0.9, 1, np.cos(np.clip((t - 0.9) / 1.3, 0, 1) * np.pi / 2) ** 2)

    hz = 44 + 170 * np.exp(-t / 0.026)
    punch = np.tanh(2.2 * np.sin(2 * np.pi * np.cumsum(hz) / SR + 0.6)) * np.exp(-t / 0.11)
    cork = np.sin(2 * np.pi * np.cumsum(300 + 420 * np.exp(-t / 0.012)) / SR) * np.exp(-t / 0.028)
    snap = _band(n, SR, 900, 5000, rng) * np.exp(-t / 0.006)
    warm = sum(a * np.sin(2 * np.pi * h * t) for h, a in ((98, 1), (146.8, 0.6), (196, 0.45)))  # low G, D, G
    warm *= (1 - np.exp(-t / 0.02)) * np.exp(-t / 0.42)
    return _master(0.95 * body + 0.95 * punch + 0.5 * cork + 0.4 * snap + 0.1 * warm, 1.0, 0.93, 0.1)


def encode(x):
    return subprocess.run(
        ["ffmpeg", "-v", "error", "-f", "f32le", "-ar", str(SR), "-ac", "1", "-i", "-", "-map_metadata", "-1",
         "-fflags", "+bitexact", "-flags:a", "+bitexact", "-c:a", "libvorbis", "-q:a", "6", "-f", "ogg", "-"],
        input=x.astype("<f4").tobytes(), capture_output=True, check=True).stdout


def build():
    out = {f"sounds/random/explode{i + 1}.ogg": encode(explosion(i)) for i in range(4)}
    out["sounds/item/totem/use_totem.ogg"] = encode(pop())
    return out
