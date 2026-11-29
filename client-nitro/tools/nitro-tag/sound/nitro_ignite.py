"""The Nitro ignite stinger: a riser into a big distorted power chord (with kick, snare and crash),
then a bright arpeggio sweeping left to right with the LED sweep. 48 kHz stereo, about 2.2 s."""
import numpy as np, wave

SR = 48000
DUR = 2.3
N = int(SR * DUR)
t = np.arange(N) / SR
L = np.zeros(N); R = np.zeros(N)
rng = np.random.default_rng(11)
HIT = 0.26  # the chord lands here

def env(t0, a, d, n=N):
    e = np.zeros(n); x = t - t0
    on = x >= 0
    e[on] = np.minimum(1, x[on] / max(a, 1e-4)) * np.exp(-np.maximum(0, x[on] - a) / d)
    return e

def lowpass(x, fc):
    a = np.exp(-2 * np.pi * fc / SR); y = np.zeros_like(x); s = 0.0
    for i in range(len(x)):
        s = (1 - a) * x[i] + a * s; y[i] = s
    return y

def highpass(x, fc): return x - lowpass(x, fc)

def place(sig, pan, gain=1.0):
    global L, R
    L += sig * gain * np.cos((pan + 1) * np.pi / 4)
    R += sig * gain * np.sin((pan + 1) * np.pi / 4)

# 1) the riser: filtered noise swelling up into the hit, sweeping up in pitch
noise = rng.standard_normal(N)
swell = np.clip((t - (HIT - 0.24)) / 0.24, 0, 1) ** 2.2 * (t < HIT + 0.01)
riser = highpass(noise, 1800) * swell
sweep = np.sin(2 * np.pi * np.cumsum(300 + 2200 * np.clip((t - (HIT - 0.24)) / 0.24, 0, 1) ** 2) / SR) * swell
place(riser * 0.18 + sweep * 0.08, -0.2); place(riser * 0.18 + sweep * 0.08, 0.2)

# 2) the power chord: E5 (E2, B2, E3, B3), each string two slightly detuned saws, pick attack,
#    driven hard, then a cab-like lowpass. Two takes, hard left and right, like a doubled riff.
def guitar(detune, seed):
    g = np.zeros(N); r = np.random.default_rng(seed)
    for f in (82.41, 123.47, 164.81, 246.94):
        for d in (-detune, detune):
            ph = r.uniform(0, 1)
            saw = 2 * ((t * f * (1 + d / 1200) + ph) % 1) - 1
            g += saw * (0.9 if f < 200 else 0.6)
    g *= env(HIT, 0.004, 0.7)
    pick = highpass(r.standard_normal(N), 2500) * env(HIT, 0.0005, 0.015) * 3
    x = (g + pick) * 3.2
    x = np.tanh(x) * 0.8 + np.tanh(x * 3) * 0.2         # distortion
    x = lowpass(lowpass(x, 2800), 3600)                  # the cab
    x *= env(HIT, 0.002, 0.65)                           # let it ring out (the drive would hold it up)
    x = x - lowpass(x, 90)                               # tighten the lows
    # a small pitch-dive "whammy" in the tail (the take bends down a little as it rings out)
    return x
gl, gr = guitar(7, 1), guitar(9, 2)
L += gl * 0.42; R += gr * 0.42

# 3) drums on the hit: kick, snare, crash
x = t - HIT
kick = np.sin(2 * np.pi * np.cumsum(np.where(x >= 0, 45 + 120 * np.exp(-x.clip(0) * 30), 0)) / SR) * env(HIT, 0.001, 0.18)
snare = (highpass(rng.standard_normal(N), 1500) * 0.7 + np.sin(2 * np.pi * 190 * t) * 0.4) * env(HIT, 0.001, 0.09)
crash_n = highpass(rng.standard_normal(N), 4500)
crash = crash_n * env(HIT, 0.002, 0.5)
place(kick * 0.9, 0); place(snare * 0.35, 0.05); place(crash * 0.13, -0.45); place(highpass(rng.standard_normal(N), 4500) * env(HIT, 0.002, 0.5) * 0.13, 0.45)

# 4) the shimmer: a bright arpeggio climbing E major, panned left to right (the LED sweep's way)
notes = [659.25, 830.61, 987.77, 1318.5, 1661.2, 1975.5, 2637.0]
for i, f in enumerate(notes):
    t0 = HIT + 0.08 + i * 0.055
    e = env(t0, 0.003, 0.35)
    bell = (np.sin(2 * np.pi * f * t) + 0.35 * np.sin(2 * np.pi * f * 2.01 * t) + 0.12 * np.sin(2 * np.pi * f * 3.98 * t)) * e
    place(bell * 0.17, -0.85 + 1.7 * i / (len(notes) - 1))
# a sparkle tail on top
sp = highpass(rng.standard_normal(N), 7000) * env(HIT + 0.45, 0.05, 0.4) * (0.5 + 0.5 * np.sin(2 * np.pi * 14 * t))
place(sp * 0.025, 0.6)

# 5) a short slap-back room so it sounds big, then master
def delay(x, ms, g): d = int(SR * ms / 1000); y = np.zeros_like(x); y[d:] = x[:-d] * g; return y
L2 = L + delay(L, 23, 0.25) + delay(R, 41, 0.18); R2 = R + delay(R, 29, 0.25) + delay(L, 37, 0.18)
fade = np.clip((DUR - t) / 0.35, 0, 1)
L2 *= fade; R2 *= fade
peak = max(np.abs(L2).max(), np.abs(R2).max())
L2 = L2 / peak * 0.89; R2 = R2 / peak * 0.89
out = (np.stack([L2, R2], 1) * 32767).astype(np.int16)
with wave.open('/home/claude/nitro-tag/sound/nitro_ignite.wav', 'wb') as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(out.tobytes())
print('ok', DUR)
