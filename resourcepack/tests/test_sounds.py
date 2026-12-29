import io
import subprocess

import numpy as np
import pytest

from cryo import sounds

SR = sounds.SR


def level(x, start, dur=0.02):
    w = x[int(start * SR):int((start + dur) * SR)]
    return 20 * np.log10(np.sqrt((w ** 2).mean()) + 1e-9)


@pytest.mark.parametrize("seed", range(4))
def test_explosion_hits_instantly_and_ends_fast(seed):
    x = sounds.explosion(seed)
    assert np.abs(x).max() <= 0.95
    assert np.abs(x[: int(0.012 * SR)]).max() > 0.5
    peak = max(level(x, t / 100) for t in range(10))
    assert level(x, 0.35 - 0.02) < peak - 30  # 0.35 s in the file is 0.5 s at the game's 0.7 speed


def test_four_different_explosions():
    a = [sounds.explosion(i) for i in range(4)]
    for i in range(4):
        for j in range(i):
            assert np.abs(a[i] - a[j]).max() > 0.1


def test_explosion_has_both_thump_and_crack():
    s = np.abs(np.fft.rfft(sounds.explosion(0))) ** 2
    f = np.fft.rfftfreq(len(sounds.explosion(0)), 1 / SR)
    low, high = s[f < 250].sum(), s[(f > 3000) & (f < 14000)].sum()
    assert low / s.sum() > 0.35 and high / s.sum() > 0.02


def centroid(x):
    s = np.abs(np.fft.rfft(x)) ** 2
    return (s * np.fft.rfftfreq(len(x), 1 / SR)).sum() / s.sum()


def test_pop_is_the_vanilla_sound_but_deeper_and_punchier():
    x, old = sounds.pop(), sounds.vanilla_pop()
    assert np.abs(x).max() <= 0.95 and 0.6 < len(x) / SR < 1.1
    # Compared moment by moment: vanilla's long rumble, which this one cuts off, would skew an overall average
    for a, b in ((0, 0.05), (0.05, 0.2)):
        a, b = int(a * SR), int(b * SR)
        assert centroid(x[a:b]) < 0.8 * centroid(old[a:b])
    # The vanilla recording, slowed down, is clearly in there once the opening punch has passed
    slow = sounds.stretch(old, sounds.POP_PITCH)
    a, b = int(0.2 * SR), int(0.45 * SR)
    assert np.corrcoef(x[a:b], slow[a:b])[0, 1] > 0.8
    # Hits hardest right at the start
    assert max(level(x, t / 100, 0.05) for t in range(12)) >= max(level(x, t / 100, 0.05) for t in range(20, 80))
    assert level(x, 0.75) < max(level(x, t / 100) for t in range(20)) - 30  # over quickly


def test_explosion_is_slightly_deeper_than_the_first_version(monkeypatch):
    now = centroid(sounds.explosion(0))
    monkeypatch.setattr(sounds, "DEEPER", 1.0)
    assert 0.8 < now / centroid(sounds.explosion(0)) < 0.95


def test_files_are_mono_48k_ogg(tmp_path):
    out = sounds.build()
    assert set(out) == {f"sounds/random/explode{i}.ogg" for i in range(1, 5)} | {"sounds/item/totem/use_totem.ogg"}
    for k, b in out.items():
        assert b[:4] == b"OggS"
        p = tmp_path / "x.ogg"
        p.write_bytes(b)
        info = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "stream=codec_name,sample_rate,channels",
                               "-of", "csv=p=0", p], capture_output=True, text=True).stdout.strip()
        assert info == "vorbis,48000,1", k
