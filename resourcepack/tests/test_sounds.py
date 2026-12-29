import subprocess

import numpy as np
import pytest

from cryo import sounds, synth
from cryo.synth import SR
from cryo.vanilla import Vanilla


@pytest.fixture(scope="session")
def made():
    return sounds.recipes()


def speed(name):
    """How fast the game plays it."""
    return {"explode": 0.7, "orb": 0.9, "successful_hit": 0.45}.get(name.split("/")[-1].rstrip("1234"), 1.0)


def decode(ogg):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", "-", "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"],
                         input=ogg, capture_output=True, check=True).stdout
    return np.frombuffer(raw, "<f4").astype(float)


def level(x, at, width=0.05):
    i = int(at * SR)
    return 20 * np.log10(np.sqrt((x[i:i + int(width * SR)] ** 2).mean()) + 1e-9)


def centroid(x):
    s = np.abs(np.fft.rfft(x)) ** 2
    return (s * np.fft.rfftfreq(len(x), 1 / SR)).sum() / s.sum()


def test_notes_are_in_tune():
    for note, f in (("G1", 49), ("A4", 440), ("B3", 246.94), ("D5", 587.33), ("E6", 1318.5)):
        assert synth.hz(note) == pytest.approx(f, rel=1e-3)


def test_makes_every_file_the_game_has_for_these_sounds(made, v):
    assert {"item/totem/use_totem", "random/orb", "random/successful_hit", "random/levelup"} < set(made)
    for prefix, count in (("random/explode", 4), ("block/respawn_anchor/charge", 3),
                          ("block/respawn_anchor/deplete", 2), ("block/respawn_anchor/set_spawn", 3)):
        assert sum(n.startswith(prefix) for n in made) == count
    for n in made:
        assert v.sound(n)[:4] == b"OggS"  # the game has a file by this name


def test_clean_no_clicks_no_clipping(made):
    for n, x in made.items():
        assert np.isfinite(x).all() and np.abs(x).max() <= 0.931, n
        assert abs(x[0]) < 0.02 and np.abs(x[-20:]).max() < 0.002, n
        assert abs(x.mean()) < 0.003, n


def test_starts_right_away(made):
    """In a fight a late sound feels like lag."""
    for n, x in made.items():
        i = np.nonzero(np.abs(x) > 0.1 * np.abs(x).max())[0][0]
        assert i / SR / speed(n) < 0.02, n


def test_about_as_loud_as_vanilla(made):
    v = Vanilla("1.21.4")
    for n, x in made.items():
        diff = synth.loudness(x) - synth.loudness(decode(v.sound(n)))
        assert -3 < diff < 7, (n, diff)


def test_everything_that_rings_is_in_g_major_pentatonic(made):
    """So overlapping pops, charges and chimes blend. Checked on the tail, after the noisy hit."""
    scale = np.array([0, 2, 4, 7, 9, 12])
    for n, x in made.items():
        s = speed(n)
        tail = x[int(0.1 * SR * s):]
        size = 1 << 18
        m = np.abs(np.fft.rfft(tail * np.hanning(len(tail)), size))
        f = np.fft.rfftfreq(size, 1 / SR) * s
        m[(f < 180) | (f > 2600)] = 0
        for _ in range(3):  # the three strongest tones
            i = m.argmax()
            semis = 12 * np.log2(f[i] / synth.G) % 12
            assert np.abs(scale - semis).min() < 0.35, (n, f[i])
            m[(f > f[i] * 0.95) & (f < f[i] * 1.05)] = 0


def test_explosion_is_still_the_hit_the_user_liked(made):
    for i in range(4):
        x, hit = made[f"random/explode{i + 1}"], sounds.thump(i)
        n = int(0.06 * SR)
        assert np.corrcoef(x[:n], hit[:n])[0, 1] > 0.85
        assert len(x) / SR < 0.65
        top = max(level(x, t / 100) for t in range(10))
        assert level(x, 0.4) < top - 30  # clear again before the next one


def test_explosions_differ(made):
    a = [made[f"random/explode{i + 1}"] for i in range(4)]
    assert all(np.corrcoef(a[i], a[j])[0, 1] < 0.9 for i in range(4) for j in range(i))


def test_pop_is_the_vanilla_sound_but_deeper_and_punchier(made):
    x, old = made["item/totem/use_totem"], sounds.vanilla_pop()
    assert 0.6 < len(x) / SR < 1.1
    # Compared moment by moment: vanilla's long rumble, which this one cuts off, would skew an overall average
    for a, b in ((0, 0.05), (0.05, 0.2)):
        a, b = int(a * SR), int(b * SR)
        assert centroid(x[a:b]) < 0.8 * centroid(old[a:b])
    slow = sounds.stretch(old, sounds.POP_PITCH)
    a, b = int(0.1 * SR), int(0.3 * SR)
    assert np.corrcoef(x[a:b], slow[a:b])[0, 1] > 0.5  # the vanilla recording is clearly in there
    assert max(level(x, t / 100) for t in range(12)) >= max(level(x, t / 100) for t in range(20, 80))
    assert level(x, 0.75) < max(level(x, t / 100) for t in range(20)) - 30  # over quickly


def test_anchor_charge_rises_and_opens_into_a_chord(made):
    for i in range(3):
        x = made[f"block/respawn_anchor/charge{i + 1}"]
        assert len(x) / SR <= 1.0
        # The power tone glides from G2 to G3 within the first 0.13 s
        def tone(at):
            w = x[int(at * SR):int((at + 0.06) * SR)]
            m = np.abs(np.fft.rfft(w * np.hanning(len(w)), 1 << 16))
            f = np.fft.rfftfreq(1 << 16, 1 / SR)
            m[(f < 85) | (f > 215)] = 0
            return f[m.argmax()]
        assert tone(0.15) > tone(0.0) * 1.3
        assert level(x, 0.12) > level(x, 0.5) + 6
    assert len({tuple(c) for c in sounds.CHARGES}) == 3


def test_files_are_mono_48k_ogg_and_survive_encoding(made, tmp_path):
    out = sounds.build()
    assert set(out) == {f"sounds/{n}.ogg" for n in made}
    for k, b in out.items():
        p = tmp_path / "x.ogg"
        p.write_bytes(b)
        info = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "stream=codec_name,sample_rate,channels",
                               "-of", "csv=p=0", p], capture_output=True, text=True).stdout.strip()
        assert info == "vorbis,48000,1", k
        x, y = made[k[7:-4]], decode(b)
        m = min(len(x), len(y))
        assert np.corrcoef(x[:m], y[:m])[0, 1] > 0.98, k
