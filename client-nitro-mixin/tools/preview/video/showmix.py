"""Soundtrack for the showcase: the song plus Wraith's own sounds where the picture shows them."""
import sys
import numpy as np
from scipy.io import wavfile

SR = 48000
BEAT = 60 / 128.0
BAR = BEAT * 4
P = '/tmp/pack17/wav/'


def bar(b, beat=0.0):
    return (b * 4 + beat) * BEAT


def load(name):
    sr, x = wavfile.read(P + name + '.wav')
    x = x.astype(np.float32) / 32768
    return x if x.ndim == 2 else np.stack([x, x], 1)


sr, song = wavfile.read(sys.argv[1])
song = song.astype(np.float32) / 32768
out = song.copy()


def put(name, t, gain):
    global out
    x = load(name) * gain
    i = int(t * SR)
    if i + len(x) > len(out):
        x = x[:len(out) - i]
    out[i:i + len(x)] += x


put('intro_oblivion_blast', bar(8), 0.32)                    # the logo drop
for i, m in enumerate(('impact', 'intro_sentinel_blast', 'intro_revenant_blast', 'intro_oblivion_blast')):
    put(m, bar(18, i * 2 + 1), 0.22)                         # the four intros, on the claps
for i, m in enumerate(('intro_oblivion_blast', 'intro_revenant_blast', 'intro_sentinel_blast', 'impact')):
    put(m, bar(30 + i * 2), 0.26 if i else 0.3)              # drop B, a model per two bars
for t, z in ((0.9, 1), (2.3, 2), (3.6, 3), (5.1, 1), (6.2, 2), (bar(6, 0.4), 3), (bar(6, 1.6), 1), (bar(6, 2.7), 2)):
    put(f'zap{z}', t, 0.22)                                  # the crown's lightning in the dark
put('model_oblivion', bar(46) - 0.45, 0.3)                   # the outro crown

peak = np.max(np.abs(out))
out = np.tanh(out / peak * 1.15) / np.tanh(1.15) * 0.95
wavfile.write(sys.argv[2], SR, (out * 32767).astype(np.int16))
print('mixed', len(out) / SR)
