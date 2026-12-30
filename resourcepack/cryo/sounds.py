"""Minecraft's own sounds, rebuilt: tighter, punchier, and with one twist that runs through all of them.

Every recipe starts from the real recording, so you know at once what you heard. The twist is the game's amethyst:
it is tuned to notes of one scale, and each hit leaves a little of that crystal ring behind."""
import subprocess
from functools import lru_cache

import numpy as np

from .synth import (SR, band, finish, grains, hall, highpass, hz, limit, loudness, lowpass, master, punch, stretch, sub)
from .vanilla import VERSIONS, Vanilla

DEEPER = 0.88  # icy hit inside the blasts: about two semitones below its first version
GAME_PITCH = 0.7  # the game plays explosions at about this speed
POP_PITCH = 0.78  # about four semitones below vanilla


def seconds(n):
    return np.arange(n) / SR


@lru_cache(maxsize=None)
def recording(name):
    """A game sound from the moment it starts. Many have 20 to 60 ms of near silence first, which feels like lag."""
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", "-", "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"],
                         input=Vanilla(VERSIONS[0]).sound(name), capture_output=True, check=True).stdout
    x = np.frombuffer(raw, "<f4").astype(float)
    start = max(0, np.nonzero(np.abs(x) > 0.1 * np.abs(x).max())[0][0] - int(0.003 * SR))
    x = x[start:].copy()
    x[:96] *= np.linspace(0, 1, 96)
    return x


def body(name, speed, hold, decay, length):
    """The recording at another speed, left alone for `hold` seconds and then faded so that it is over in time."""
    x = stretch(recording(name), speed)[: int(length * SR)]
    x = np.pad(x, (0, int(length * SR) - len(x)))
    x = x * np.exp(-np.maximum(seconds(len(x)) - hold, 0) / decay)
    return x / np.abs(x).max()


# The amethyst recordings and the pitch of their loudest tone
AMETHYST = (("block/amethyst/step1", 3952), ("block/amethyst/step9", 3520), ("block/amethyst/step5", 5272))
SHATTER = (("block/amethyst_cluster/break1", 4431), ("block/amethyst_cluster/break2", 3521),
           ("block/amethyst_cluster/break3", 2956), ("block/amethyst_cluster/break4", 5273))


def crystal(length, notes, start=0.0, gap=0.03, fade=0.9, decay=0.3, source=AMETHYST):
    """Amethyst struck once per note, each strike a little softer. Slowed-down room noise below the note is cut."""
    out = np.zeros(int(length * SR))
    for i, note in enumerate(notes):
        name, tone = source[i % len(source)]
        speed = hz(note) / tone
        x = highpass(stretch(recording(name)[: int(length * speed * SR)], speed), SR, hz(note) * 0.6)
        x = x / np.abs(x).max() * np.exp(-seconds(len(x)) / decay)
        at = int((start + i * gap) * SR)
        m = min(len(x), len(out) - at)
        out[at:at + m] += x[:m] * fade ** i
    return out


def put(length, x):
    n = int(length * SR)
    return np.pad(x[:n], (0, max(0, n - len(x))))


def vanilla_loudness(name):
    return loudness(recording(name))


# ---- crystal, anchor and TNT blasts --------------------------------------------------------------------------

def thump(seed=0):
    """The icy hit at the front of every blast."""
    rng = np.random.default_rng(100 + seed)
    n = int(0.52 * SR)
    t = seconds(n)
    k = (1.0, 0.94, 1.07, 0.98)[seed % 4]
    phase = 2 * np.pi * np.cumsum(k * (47 + 150 * np.exp(-t / 0.024))) / SR
    low = np.tanh(2.4 * np.sin(phase + 0.9)) * np.exp(-t / 0.085)
    knock = np.sin(2 * phase) * np.exp(-t / 0.035)
    mid = band(n, SR, 160, 850, rng) * np.exp(-t / 0.036)
    click = band(n, SR, 1500, 12000, rng) * np.exp(-t / 0.0035)
    frost = band(n, SR, 3800, 12500, rng) * np.exp(-t / 0.024)
    shards = grains(n, SR, 20, 0.028, 2300 * k, 7600 * k, 0.004, 0.018, rng)
    x = 0.78 * low + 0.35 * knock + 0.6 * mid + 0.9 * click + 0.5 * frost + 0.6 * shards
    return stretch(master(x, 1.25, 1.0, 0.25), DEEPER)


BLAST_NOTES = (("D6", "G6", "B6"), ("B5", "E6", "A6"), ("E6", "G6", "D7"), ("A5", "D6", "G6"))


def heard_explosion(seed=0):
    """Vanilla's boom with the long rumble cut off, a mace-like slam under it, and crystal shattering out of it."""
    rng = np.random.default_rng(200 + seed)
    length = 1.15
    n = int(length * SR)
    boom = punch(body(f"random/explode{seed + 1}", GAME_PITCH * 0.95, 0.07, 0.17, length), 0.5)
    slam = body(f"item/mace/smash_ground{seed % 3 + 1}", 0.82, 0.04, 0.09, length)
    hit = put(length, thump(seed))
    drop = sub(n, SR, 88, 37, 0.07, 0.006, 0.17)
    shatter = highpass(crystal(length, BLAST_NOTES[seed][:1], 0.004, source=SHATTER[seed:] + SHATTER[:seed]), SR, 500)
    ring = crystal(length, BLAST_NOTES[seed], 0.03, 0.04, 0.92, 0.36)
    space = hall(0.5 * shatter + 0.5 * ring + 0.3 * highpass(boom, SR, 500), SR, 0.75, rng, 0.7)
    x = np.tanh(0.95 * boom + 0.6 * slam + 0.6 * hit + 0.55 * drop) + 0.4 * shatter + 0.33 * ring + 0.2 * space
    return finish(x, -9.5, 0.35)


def explosion(seed=0):
    """Sped up, because the game slows explosions down again."""
    return limit(stretch(heard_explosion(seed), 1 / GAME_PITCH), 0.93)


# ---- totem ---------------------------------------------------------------------------------------------------

def pop():
    """The vanilla totem four semitones down, with a real pop on the front and crystal rising out of it."""
    rng = np.random.default_rng(7)
    length = 1.1
    n = int(length * SR)
    t = seconds(n)
    main = punch(body("item/totem/use_totem", POP_PITCH, 0.16, 0.17, length), 0.4)
    main = lowpass(main, SR, 6500)  # takes the edge off the hiss
    fall = 2 * np.pi * np.cumsum(hz("G1") + 170 * np.exp(-t / 0.026)) / SR
    thud = np.tanh(2.2 * np.sin(fall + 0.6)) * np.exp(-t / 0.11)
    cork = put(length, stretch(recording("random/pop"), 0.5))
    cork /= np.abs(cork).max()
    snap = body("item/shield/block1", 0.9, 0.01, 0.02, length)
    rise = crystal(length, ("G5", "B5", "D6", "G6"), 0.035, 0.045, 0.97, 0.36)
    space = hall(0.7 * rise + 0.3 * highpass(main, SR, 300), SR, 0.8, rng, 0.7)
    x = np.tanh(1.05 * main + 0.8 * thud + 0.45 * cork + 0.2 * snap) + 0.4 * rise + 0.26 * space
    return finish(x, -7.8, 0.3)


# ---- respawn anchor ------------------------------------------------------------------------------------------

CHARGE_NOTES = (("G5", "B5", "D6", "G6"), ("A5", "D6", "E6", "A6"), ("B5", "D6", "G6", "B6"))


def charge(seed=0):
    """Vanilla's charge, but it locks in with a clunk, swells up from below and sparkles upward."""
    rng = np.random.default_rng(300 + seed)
    length = 1.15
    n = int(length * SR)
    t = seconds(n)
    main = body(f"block/respawn_anchor/charge{seed + 1}", 1.0, 0.42, 0.17, length)
    clunk = body(f"block/end_portal/eyeplace{seed + 1}", 0.8, 0.05, 0.05, length)
    metal = body(f"item/armor/equip_netherite{seed + 1}", 0.8, 0.05, 0.05, length)
    seat = sub(n, SR, 150, hz("G1"), 0.018, 0.001, 0.06)
    rise = np.minimum(t / 0.3, 1)
    swell = np.sin(2 * np.pi * np.cumsum(hz("G1") * 2 ** rise) / SR) * rise * np.exp(-np.maximum(t - 0.3, 0) / 0.14)
    sparkle = crystal(length, CHARGE_NOTES[seed], 0.07, 0.07, 1.0)
    space = hall(0.8 * sparkle + 0.3 * highpass(main, SR, 300), SR, 0.9, rng, 0.8)
    x = main + 0.34 * clunk + 0.2 * metal + 0.42 * seat + 0.2 * swell + 0.42 * sparkle + 0.28 * space
    return finish(x, vanilla_loudness(f"block/respawn_anchor/charge{seed + 1}") + 3.5, 0.3)


def deplete(seed=0):
    """Vanilla's power-down with the same crystal falling."""
    rng = np.random.default_rng(400 + seed)
    length, name = 1.1, f"block/respawn_anchor/deplete{seed + 1}"
    main = body(name, 0.94, 0.3, 0.17, length)
    fall = crystal(length, CHARGE_NOTES[seed][::-1], 0.01, 0.075, 0.95)
    space = hall(0.8 * fall + 0.3 * main, SR, 0.9, rng, 0.6)
    return finish(main + 0.3 * fall + 0.24 * space, vanilla_loudness(name) + 1.5, 0.3)


def set_spawn(seed=0):
    rng = np.random.default_rng(500 + seed)
    length, name = 1.7, f"block/respawn_anchor/set_spawn{seed + 1}"
    main = body(name, 1.0, 0.7, 0.28, length)
    chord = crystal(length, (("G5", "B5", "D6"), ("G5", "D6", "E6"), ("A5", "D6", "G6"))[seed], 0.01, 0.09, 1.0)
    space = hall(0.8 * chord + 0.3 * main, SR, 1.3, rng, 0.7)
    return finish(main + 0.34 * chord + 0.28 * space, vanilla_loudness(name) + 2.5, 0.3)


# ---- hits, pearls and breaking -------------------------------------------------------------------------------

def solid(name, speed=0.95, weight=0.16, ice=0.0, note="G6", snap=0.5, more=1.5):
    """The recording a little deeper, with a harder front edge and a short knock under it. ice adds crystal."""
    x = punch(stretch(recording(name), speed), snap)
    length = len(x) / SR + (0.12 if ice else 0.03)
    x = put(length, x / np.abs(x).max())
    n = len(x)
    knock = sub(n, SR, 165, 58, 0.014, 0.0008, 0.035)
    x = np.tanh(x + weight * knock) + ice * crystal(length, (note,), 0.002, decay=0.12, source=SHATTER[1:])
    return finish(x, vanilla_loudness(name) + more, 0.25)


def hits():
    out = {}
    at = "entity/player/attack/"
    for i in range(3):  # a crit is a quick run of impacts, so its timing stays and it gets a glint of crystal
        out[f"{at}crit{i + 1}"] = solid(f"{at}crit{i + 1}", 0.98, 0.2, 0.13, ("G6", "A6", "B6")[i], 0.3)
    for i in range(6):
        out[f"{at}strong{i + 1}"] = solid(f"{at}strong{i + 1}")
    for i in range(4):
        out[f"{at}knockback{i + 1}"] = solid(f"{at}knockback{i + 1}", 0.94, 0.2, 0.06, ("D6", "E6", "G6", "A6")[i])
    for i in range(7):
        out[f"{at}sweep{i + 1}"] = solid(f"{at}sweep{i + 1}", 0.94, 0.08, 0.04, "D7", 0.2, 0)
    for i, n in enumerate(("mob/endermen/portal", "mob/endermen/portal2")):  # where a pearl lands
        out[n] = solid(n, 0.92, 0.2, 0.2, ("D6", "G6")[i], 0.3, 1)
    out["random/break"] = solid("random/break", 0.92, 0.25, 0.3, "E6")  # shield, armor or tool gone
    return out


# ---- chimes --------------------------------------------------------------------------------------------------

def chime(name, speed, notes, gap, length, ring=0.3, played=1.0):
    """Vanilla's chime, slightly warmer, doubled by crystal. `played` is how fast the game plays it."""
    rng = np.random.default_rng(len(name))
    main = put(length, stretch(recording(name), speed * played))
    main /= np.abs(main).max()
    bells = crystal(length, notes, 0.0, gap, 0.95)
    x = finish(main + ring * bells + 0.05 * hall(main + bells, SR, length * 0.8, rng, 0.8), -13, 0.35)
    return limit(stretch(x, 1 / played), 0.93)


def recipes():
    out = {f"random/explode{i + 1}": explosion(i) for i in range(4)}
    out["item/totem/use_totem"] = pop()
    out |= {f"block/respawn_anchor/charge{i + 1}": charge(i) for i in range(3)}
    out |= {f"block/respawn_anchor/deplete{i + 1}": deplete(i) for i in range(2)}
    out |= {f"block/respawn_anchor/set_spawn{i + 1}": set_spawn(i) for i in range(3)}
    out |= hits()
    out["random/orb"] = chime("random/orb", 0.927, ("D6", "A6"), 0.03, 0.6)
    out["random/successful_hit"] = chime("random/successful_hit", 0.927, ("D5", "G5"), 0.02, 0.7, 0.35, 0.45)
    out["random/levelup"] = chime("random/levelup", 0.93, ("G5", "B5", "D6", "G6", "B6"), 0.09, 1.6)
    return out


def encode(x):
    return subprocess.run(
        ["ffmpeg", "-v", "error", "-f", "f32le", "-ar", str(SR), "-ac", "1", "-i", "-", "-map_metadata", "-1",
         "-fflags", "+bitexact", "-flags:a", "+bitexact", "-c:a", "libvorbis", "-q:a", "6", "-f", "ogg", "-"],
        input=x.astype("<f4").tobytes(), capture_output=True, check=True).stdout


def build():
    return {f"sounds/{name}.ogg": encode(x) for name, x in recipes().items()}
