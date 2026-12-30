import subprocess

import numpy as np
import pytest

from cryo import sounds, synth
from cryo.synth import SR


@pytest.fixture(scope="session")
def made():
    return sounds.recipes()


def speed(name):
    """How fast the game plays it."""
    return {"explode": 0.7, "successful_hit": 0.45}.get(name.split("/")[-1].rstrip("1234"), 1.0)


def heard(made, name):
    return made[name] if speed(name) == 1 else synth.stretch(made[name], speed(name))


def decode(ogg):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", "-", "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"],
                         input=ogg, capture_output=True, check=True).stdout
    return np.frombuffer(raw, "<f4").astype(float)


def level(x, at, width=0.05):
    i = int(at * SR)
    return 20 * np.log10(np.sqrt((x[i:i + int(width * SR)] ** 2).mean()) + 1e-9)


def tones(x, count, low=500, high=3500):
    """The strongest tones, loudest first."""
    size = 1 << 18
    m, f = np.abs(np.fft.rfft(x * np.hanning(len(x)), size)), np.fft.rfftfreq(size, 1 / SR)
    m[(f < low) | (f > high)] = 0
    out = []
    for _ in range(count):
        out.append(f[m.argmax()])
        m[(f > out[-1] * 0.96) & (f < out[-1] * 1.04)] = 0
    return out


def picture(x):
    """A small spectrogram of the first 0.45 s: which bands are loud, and when."""
    x = np.pad(x[: int(0.45 * SR)], (0, max(0, int(0.45 * SR) - len(x))))
    frames = x[: len(x) // 1800 * 1800].reshape(-1, 1800) * np.hanning(1800)
    p, f = np.abs(np.fft.rfft(frames, 4096)) ** 2, np.fft.rfftfreq(4096, 1 / SR)
    edges = np.geomspace(60, 14000, 21)
    bands = np.stack([p[:, (f >= a) & (f < b)].sum(1) for a, b in zip(edges, edges[1:])], 1)
    db = 10 * np.log10(bands + 1e-12)
    return np.maximum(db, db.max() - 50).ravel()


def test_notes_and_crystal_are_in_tune():
    for note, f in (("G1", 49), ("A4", 440), ("B3", 246.94), ("D5", 587.33), ("E6", 1318.5)):
        assert synth.hz(note) == pytest.approx(f, rel=1e-3)
    for source in (sounds.AMETHYST, sounds.SHATTER):
        for one in source:
            assert tones(sounds.crystal(1, ("G6",), source=(one,)), 1)[0] == pytest.approx(synth.hz("G6"), rel=0.01)


def test_resampling_is_exact():
    t = np.arange(SR) / SR
    for s in (0.7, 0.78, 1 / 0.45):
        y = synth.stretch(np.sin(2 * np.pi * 1000 * t), s)
        assert len(y) == round(SR / s) and tones(y, 1, 100, 9000)[0] == pytest.approx(1000 * s, rel=0.002)


def test_covers_every_variation_the_game_has(made, v):
    hit = "entity/player/attack/"
    for prefix, count in (("random/explode", 4), ("block/respawn_anchor/charge", 3), ("block/respawn_anchor/deplete", 2),
                          ("block/respawn_anchor/set_spawn", 3), (hit + "crit", 3), (hit + "strong", 6),
                          (hit + "knockback", 4), (hit + "sweep", 7), ("mob/endermen/portal", 2)):
        assert sum(n.startswith(prefix) for n in made) == count, prefix
    assert {"item/totem/use_totem", "random/orb", "random/successful_hit", "random/levelup", "random/break"} < set(made)
    for n in made:
        assert v.sound(n)[:4] == b"OggS"  # the game has a file by this name


def test_clean_no_clicks_no_clipping(made):
    for n, x in made.items():
        assert np.isfinite(x).all() and np.abs(x).max() <= 0.931, n
        assert abs(x[0]) < 0.02 and np.abs(x[-20:]).max() < 0.003, n
        s = np.abs(np.fft.rfft(x, 1 << 18)) ** 2
        assert s[np.fft.rfftfreq(1 << 18, 1 / SR) < 18].sum() < 0.03 * s.sum(), n  # no offset or rumble you cannot hear


def test_starts_right_away(made):
    """In a fight a late sound feels like lag. Vanilla's own files start 20 to 60 ms late."""
    for n in made:
        x = heard(made, n)
        assert np.nonzero(np.abs(x) > 0.1 * np.abs(x).max())[0][0] / SR < 0.02, n


def test_about_as_loud_as_vanilla(made):
    for n, x in made.items():
        assert -3 < synth.loudness(x) - sounds.vanilla_loudness(n) < 5, n


def test_each_sound_is_still_recognizably_the_minecraft_one(made):
    """Next to every other vanilla sound in the pack, each new one is most like its own original."""
    family = lambda n: n.split("/")[-1].rstrip("1234567").replace("successful_hit", "orb")
    old = {n: picture(sounds.stretch(sounds.recording(n), speed(n))) for n in made}
    for n in made:
        new = picture(heard(made, n))
        like = {}
        for m, p in old.items():
            if speed(m) == speed(n):
                like[family(m)] = max(like.get(family(m), -1), np.corrcoef(new, p)[0, 1])
        assert max(like, key=like.get) == family(n), (n, like)
        # Chimes are a few thin tones, so tuning them down slightly to fit the scale moves them to the next band over
        assert like[family(n)] > (0.55 if family(n) in ("orb", "levelup") else 0.7), (n, like[family(n)])


def test_big_sounds_leave_a_crystal_ring_in_tune(made):
    """The twist: once the hit is over, what is left is amethyst on the notes of the chord."""
    chords = {f"random/explode{i + 1}": c for i, c in enumerate(sounds.BLAST_NOTES)}
    chords |= {f"block/respawn_anchor/charge{i + 1}": c for i, c in enumerate(sounds.CHARGE_NOTES)}
    chords["item/totem/use_totem"] = ("G5", "B5", "D6", "G6")
    for n, notes in chords.items():
        tail = heard(made, n)[int(0.5 * SR): int(0.95 * SR)]
        assert min(abs(tones(tail, 1)[0] / synth.hz(x) - 1) for x in notes) < 0.02, n


def test_blasts_and_pop_clear_out_for_the_next_one(made):
    for n in ("item/totem/use_totem", *(f"random/explode{i + 1}" for i in range(4))):
        x = heard(made, n)
        top = max(level(x, t / 100) for t in range(12))
        assert top >= max(level(x, t / 100) for t in range(15, 80)), n  # front-loaded
        assert level(x, 0.6) < top - 17 and level(x, 0.9) < top - 28, n


def test_sword_hits_stay_short_and_clear(made):
    """You hear these constantly. No long ring, and not muffled."""
    def bright(x):
        s = np.abs(np.fft.rfft(x)) ** 2
        return (s * np.fft.rfftfreq(len(x), 1 / SR)).sum() / s.sum()

    for n, x in made.items():
        if n.startswith("entity/player/attack/"):
            old = sounds.recording(n)
            assert len(x) <= len(old) / 0.94 + 0.2 * SR, n
            assert bright(x) > 0.65 * bright(old), n


def test_variations_differ(made):
    for prefix in ("random/explode", "block/respawn_anchor/charge", "entity/player/attack/crit"):
        a = [x for n, x in made.items() if n.startswith(prefix)]
        for i in range(len(a)):
            for j in range(i):
                m = min(len(a[i]), len(a[j]))
                assert np.corrcoef(a[i][:m], a[j][:m])[0, 1] < 0.9


def test_files_are_mono_48k_ogg_and_survive_encoding(made, tmp_path):
    for n in ("random/explode1", "item/totem/use_totem", "block/respawn_anchor/charge1", "random/successful_hit"):
        b = sounds.encode(made[n])
        p = tmp_path / "x.ogg"
        p.write_bytes(b)
        info = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "stream=codec_name,sample_rate,channels",
                               "-of", "csv=p=0", p], capture_output=True, text=True).stdout.strip()
        assert info == "vorbis,48000,1", n
        y = decode(b)
        m = min(len(made[n]), len(y))
        assert np.corrcoef(made[n][:m], y[:m])[0, 1] > 0.97, n
