"""The recipes: icy blasts, a deep totem pop, anchors that sing, and matching chimes.

Each one is a punch first and a chord second. The tail stays short and quiet so that a fast fight stays clear."""
import subprocess
from functools import lru_cache

import numpy as np

from .synth import SR, band, bell, choir, finish, grains, hall, highpass, hz, master, stretch, sub
from .vanilla import VERSIONS, Vanilla

DEEPER = 0.88  # blast speed: about two semitones below the first version of the sound
GAME_PITCH = 0.7  # the game plays explosions at about this speed, so they are written pre-sped-up
POP_PITCH = 0.78  # about four semitones below vanilla


def seconds(n, sr=SR):
    return np.arange(n) / sr


def strum(n, sr, notes, start, gap, decay, soften=0.86):
    """Bells one after another, each a little quieter and shorter."""
    return sum(bell(n, sr, hz(x), decay * soften ** i, start + i * gap) * soften ** i for i, x in enumerate(notes))


def add(a, b, gain=1.0):
    """a + b * gain, where b may be shorter."""
    a = a.copy()
    m = min(len(a), len(b))
    a[:m] += b[:m] * gain
    return a


# ---- crystal, anchor and TNT blasts --------------------------------------------------------------------------

def thump(seed=0):
    """The icy hit itself."""
    rng = np.random.default_rng(100 + seed)
    sr = SR * GAME_PITCH
    n = int(0.52 * sr)
    t = seconds(n, sr)
    k = (1.0, 0.94, 1.07, 0.98)[seed % 4]

    phase = 2 * np.pi * np.cumsum(k * (47 + 150 * np.exp(-t / 0.024))) / sr
    low = np.tanh(2.4 * np.sin(phase + 0.9)) * np.exp(-t / 0.085)
    knock = np.sin(2 * phase) * np.exp(-t / 0.035)
    body = band(n, sr, 160, 850, rng) * np.exp(-t / 0.036)
    click = band(n, sr, 1500, 12000, rng) * np.exp(-t / 0.0035)
    frost = band(n, sr, 3800, 12500, rng) * np.exp(-t / 0.024)
    shards = grains(n, sr, 20, 0.028, 2300 * k, 7600 * k, 0.004, 0.018, rng)
    air = band(n, sr, 60, 420, rng) * np.exp(-t / 0.085) * (1 - np.exp(-t / 0.012))
    x = 0.78 * low + 0.35 * knock + 0.6 * body + 0.9 * click + 0.7 * frost + 0.95 * shards + 0.2 * air
    return stretch(master(x, 1.25, 1.0, 0.25), DEEPER)


# Notes and how loud: the hit has to stay in front of the chord in all four
BLAST_CHORDS = (("G5", "D6", "B6"), ("D5", "A5", "E6"), ("B5", "E6", "G6"), ("A5", "D6", "G6"))
BLAST_CHORD_GAIN = (0.5, 1.0, 1.0, 0.75)


def explosion(seed=0):
    """The hit, a sub that rolls on under it, and a breath of choir and glass in the hall behind."""
    rng = np.random.default_rng(200 + seed)
    sr = SR * GAME_PITCH
    n = int(0.85 * sr)
    chord = BLAST_CHORDS[seed % 4]
    hit = add(np.zeros(n), thump(seed))
    roll = sub(n, sr, 66, 39, 0.06, 0.03, 0.12)
    glass = strum(n, sr, chord, 0.008, 0.016, 0.12)
    voices = choir(n, sr, [hz(x) / 4 for x in chord] + [hz(chord[0]) / 2], 0.025, 0.12, rng, 3)
    halo = strum(n, sr, [x[0] + str(int(x[1]) + 1) for x in chord[:2]], 0.02, 0.02, 0.12)
    space = hall(0.5 * glass + 0.4 * voices + 0.2 * halo + 0.3 * highpass(hit, sr, 700), sr, 0.65, rng, 0.8)
    bloom = BLAST_CHORD_GAIN[seed % 4] * (0.12 * glass + 0.085 * voices + 0.22 * space)
    return finish(1.0 * hit + 0.45 * roll + bloom, -10, 0.35, sr)


# ---- totem ---------------------------------------------------------------------------------------------------

@lru_cache(maxsize=1)
def vanilla_pop():
    ogg = Vanilla(VERSIONS[0]).sound("item/totem/use_totem")
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", "-", "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"],
                         input=ogg, capture_output=True, check=True).stdout
    return np.frombuffer(raw, "<f4").astype(float)


def pop():
    """The vanilla totem, deeper, with a solid punch on the front and a chord blooming out of it."""
    rng = np.random.default_rng(7)
    n = int(1.0 * SR)
    t = seconds(n)
    body = stretch(vanilla_pop(), POP_PITCH)[:n]
    f = np.fft.rfftfreq(n, 1 / SR)
    body = np.fft.irfft(np.fft.rfft(body) / np.sqrt(1 + (f / 5200) ** 4), n)  # takes the edge off the hiss
    body *= np.exp(-np.maximum(t - 0.12, 0) / 0.14)

    fall = 2 * np.pi * np.cumsum(hz("G1") + 170 * np.exp(-t / 0.026)) / SR
    punch = np.tanh(2.2 * np.sin(fall + 0.6)) * np.exp(-t / 0.12)
    cork = np.sin(2 * np.pi * np.cumsum(300 + 420 * np.exp(-t / 0.012)) / SR) * np.exp(-t / 0.028)
    snap = band(n, SR, 900, 5000, rng) * np.exp(-t / 0.006)
    voices = choir(n, SR, [hz(x) for x in ("G2", "D3", "B3", "D4")], 0.022, 0.19, rng)
    glass = strum(n, SR, ("G4", "B4", "D5", "G5"), 0.012, 0.026, 0.2)
    halo = strum(n, SR, ("D6", "G6"), 0.05, 0.03, 0.2)
    space = hall(0.6 * voices + 0.5 * glass + 0.14 * halo + 0.25 * highpass(body, SR, 300), SR, 0.8, rng, 0.7)
    hit = np.tanh(1.0 * body + 1.05 * punch + 0.42 * cork + 0.2 * snap)
    return finish(hit + 0.24 * voices + 0.13 * glass + 0.3 * space, -8.5, 0.3)


# ---- respawn anchor ------------------------------------------------------------------------------------------

CHARGES = (("G4", "D5", "G5", "B5"), ("A4", "D5", "A5", "D6"), ("B4", "E5", "G5", "E6"))


def charge(seed=0):
    """Glowstone clicks in, power glides up an octave, and it opens into a chord."""
    rng = np.random.default_rng(300 + seed)
    n = int(1.0 * SR)
    t = seconds(n)
    notes = CHARGES[seed % 3]
    root = hz("G2")
    click = (sum(np.sin(2 * np.pi * f * t) * np.exp(-t / d) for f, d in ((1870, 0.012), (3140, 0.008), (4710, 0.005)))
             / 3 + 0.5 * band(n, SR, 1500, 9000, rng) * np.exp(-t / 0.004))
    seat = sub(n, SR, 150, hz("G1"), 0.018, 0.001, 0.07)
    rise = np.minimum(t / 0.13, 1)
    phase = 2 * np.pi * np.cumsum(root * 2 ** (rise ** 1.6)) / SR
    power = sum(np.sin(k * phase) / k ** 1.4 for k in range(1, 7)) * (0.25 + 0.75 * rise) * np.exp(-np.maximum(t - 0.13, 0) / 0.16)
    sweep = band(n, SR, 2500, 9000, rng) * rise ** 2 * np.exp(-np.maximum(t - 0.13, 0) / 0.05)
    glass = strum(n, SR, notes, 0.03, 0.04, 0.2, 0.93)
    late = int(0.1 * SR)
    voices = np.concatenate([np.zeros(late), choir(n - late, SR, [root, hz("D3")] + [hz(x) / 2 for x in notes[:3]], 0.035, 0.16, rng)])
    warm = sub(n, SR, hz("G1"), hz("G1"), 1, 0.06, 0.17)
    halo = strum(n, SR, [notes[2][0] + "6", notes[1][0] + "6"], 0.12, 0.04, 0.2)
    space = hall(0.7 * glass + 0.6 * voices + 0.18 * halo + 0.2 * power + 0.3 * sweep, SR, 0.9, rng, 0.85)
    return finish(0.6 * click + 0.8 * seat + 0.2 * power + 0.1 * sweep + 0.32 * glass + 0.34 * voices + 0.4 * warm
                  + 0.42 * space, -11, 0.35)


def deplete(seed=0):
    """The charge running out: the same bells going down, and the power falling away."""
    rng = np.random.default_rng(400 + seed)
    n = int(1.0 * SR)
    t = seconds(n)
    phase = 2 * np.pi * np.cumsum(hz("G2") * (1 + np.exp(-t / 0.12))) / SR
    power = sum(np.sin(k * phase) / k ** 1.5 for k in range(1, 6)) * np.exp(-t / 0.2)
    glass = strum(n, SR, CHARGES[seed][::-1], 0.002, 0.055, 0.22, 0.9)
    voices = choir(n, SR, [hz("G2"), hz("D3"), hz("A3")], 0.03, 0.2, rng)
    space = hall(0.7 * glass + 0.5 * voices, SR, 1.0, rng, 0.6)
    return finish(0.25 * power + 0.35 * glass + 0.35 * voices + 0.5 * space, -14, 0.3)


def set_spawn(seed=0):
    """The full chord, held a little longer."""
    rng = np.random.default_rng(500 + seed)
    n = int(1.7 * SR)
    notes = (("G4", "B4", "D5"), ("G4", "D5", "E5"), ("A4", "D5", "G5"))[seed]
    glass = strum(n, SR, notes, 0.002, 0.07, 0.42, 0.95)
    voices = choir(n, SR, [hz("G2"), hz("D3")] + [hz(x) / 2 for x in notes], 0.07, 0.42, rng)
    warm = sub(n, SR, hz("G1"), hz("G1"), 1, 0.05, 0.4)
    space = hall(0.6 * glass + 0.6 * voices, SR, 1.5, rng, 0.7)
    return finish(0.3 * glass + 0.5 * voices + 0.4 * warm + 0.55 * space, -15, 0.35)


# ---- chimes --------------------------------------------------------------------------------------------------

def chime(notes, gap, decay, length, seed, loud=-12.5, speed=1.0):
    """Bells with a little air. speed is how fast the game plays it, so that it still lands in key."""
    rng = np.random.default_rng(seed)
    sr = SR * speed
    n = int(length * sr)
    glass = strum(n, sr, notes, 0.0, gap, decay, 0.95)
    return finish(glass + 0.45 * hall(glass, sr, length * 0.8, rng, 0.8), loud, 0.35, sr)


def recipes():
    out = {f"random/explode{i + 1}": explosion(i) for i in range(4)}
    out["item/totem/use_totem"] = pop()
    out |= {f"block/respawn_anchor/charge{i + 1}": charge(i) for i in range(3)}
    out |= {f"block/respawn_anchor/deplete{i + 1}": deplete(i) for i in range(2)}
    out |= {f"block/respawn_anchor/set_spawn{i + 1}": set_spawn(i) for i in range(3)}
    out["random/orb"] = chime(("D6", "A6"), 0.028, 0.1, 0.55, 11, speed=0.9)
    out["random/successful_hit"] = chime(("G5", "D6"), 0.02, 0.13, 0.5, 12, speed=0.45)
    out["random/levelup"] = chime(("G4", "B4", "D5", "G5", "B5", "D6"), 0.075, 0.36, 1.5, 13)
    return out


def encode(x):
    return subprocess.run(
        ["ffmpeg", "-v", "error", "-f", "f32le", "-ar", str(SR), "-ac", "1", "-i", "-", "-map_metadata", "-1",
         "-fflags", "+bitexact", "-flags:a", "+bitexact", "-c:a", "libvorbis", "-q:a", "6", "-f", "ogg", "-"],
        input=x.astype("<f4").tobytes(), capture_output=True, check=True).stdout


def build():
    return {f"sounds/{name}.ogg": encode(x) for name, x in recipes().items()}
