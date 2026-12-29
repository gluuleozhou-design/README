"""Synthesized sounds: an icy thump for explosions, a glass shatter and rising chime for totem pops."""
import subprocess

import numpy as np

SR = 48000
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
    return _master(x, 1.25, 0.93, 0.25)


NOTES = ((880.00, 0.045, 0.55), (1108.73, 0.105, 0.65), (1318.51, 0.165, 0.8), (1760.00, 0.235, 1.0))  # A C# E A


def _bell(n, at, hz, amp, length):
    t = np.arange(n) / SR - at
    on = t >= 0
    t = np.where(on, t, 0)
    x = np.zeros(n)
    for ratio, a in ((1, 1.0), (2.0, 0.42), (3.01, 0.22), (4.17, 0.13), (5.43, 0.07)):
        x += a * np.sin(2 * np.pi * hz * ratio * t) * np.exp(-t * ratio ** 0.75 / length)
    x += 0.35 * np.sin(2 * np.pi * hz * 1.0035 * t) * np.exp(-t / length)  # slow shimmer
    return amp * x * on * (1 - np.exp(-t / 0.0012))


def pop():
    rng = np.random.default_rng(7)
    n = int(1.25 * SR)
    t = np.arange(n) / SR

    f = 62 + 150 * np.exp(-t / 0.02)
    thup = np.tanh(2 * np.sin(2 * np.pi * np.cumsum(f) / SR + 0.8)) * np.exp(-t / 0.06)
    snap = _band(n, SR, 2500, 14000, rng) * np.exp(-t / 0.004)
    dust = _band(n, SR, 6000, 15000, rng) * np.exp(-t / 0.045)
    shards = _grains(n, SR, 46, 0.05, 3000, 10500, 0.006, 0.04, rng)
    lift = np.sin(2 * np.pi * np.cumsum(440 * 4 ** np.clip(t / 0.235, 0, 1)) / SR)
    lift *= np.clip(t / 0.235, 0, 1) ** 1.5 * np.exp(-np.maximum(t - 0.235, 0) / 0.02)
    chime = sum(_bell(n, at, hz, a, 0.17 if hz < 1700 else 0.3) for hz, at, a in NOTES)
    dry = 0.7 * thup + 0.65 * snap + 0.2 * dust + 0.36 * shards + 0.1 * lift + 0.46 * chime

    m = int(0.4 * SR)
    room = _band(m, SR, 900, 9000, rng) * np.exp(-np.arange(m) / SR / 0.085)
    size = 1 << int(np.ceil(np.log2(n + m)))
    wet = np.fft.irfft(np.fft.rfft(0.3 * shards + 0.5 * chime, size) * np.fft.rfft(room, size), size)[:n]
    return _master(dry + 0.2 * wet / np.abs(wet).max(), 0.95, 0.93, 0.35)


def encode(x):
    return subprocess.run(
        ["ffmpeg", "-v", "error", "-f", "f32le", "-ar", str(SR), "-ac", "1", "-i", "-", "-map_metadata", "-1",
         "-fflags", "+bitexact", "-flags:a", "+bitexact", "-c:a", "libvorbis", "-q:a", "6", "-f", "ogg", "-"],
        input=x.astype("<f4").tobytes(), capture_output=True, check=True).stdout


def build():
    out = {f"sounds/random/explode{i + 1}.ogg": encode(explosion(i)) for i in range(4)}
    out["sounds/item/totem/use_totem.ogg"] = encode(pop())
    return out
