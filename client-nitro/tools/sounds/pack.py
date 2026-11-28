"""Wraith sound pack v2: deep, warm, tactile. Built from scratch (no samples).

Writes WAV previews, stereo OGG for the launcher and mono OGG for the client.
usage: python3 pack.py OUTDIR
"""
import os
import sys
import subprocess
import numpy as np
from scipy.io import wavfile
from dsp import *

OUT = sys.argv[1]
os.makedirs(OUT + '/wav', exist_ok=True)
os.makedirs(OUT + '/ogg', exist_ok=True)
os.makedirs(OUT + '/mono', exist_ok=True)

g = np.random.default_rng(42)

# ------------------------------------------------------------------ building blocks

def tail(x, sec=0.05):
    """Fade the last few ms so nothing ends with a click."""
    k = min(n(sec), len(x))
    x = x.copy(); x[-k:] *= np.linspace(1, 0, k) ** 2
    return x

def thock(pitch=1.0, weight=1.0, bright=1.0, dur=0.26, body_tau=0.026):
    """A heavy, satisfying key 'thock': crisp transient, pitched wooden body, sub thump."""
    t = T(dur)
    tr = bp(noise(dur), 1300 * bright, 5000 * bright) * expenv(dur, 0.0002, 0.0009) * 0.5
    body = osc(235 * pitch * (0.71 + 0.29 * np.exp(-t / 0.011)), dur) * expenv(dur, 0.0006, body_tau) * 0.95
    wood = bp(noise(dur), 470 * pitch, 900 * pitch) * expenv(dur, 0.0005, 0.011) * 0.38
    sub = osc(92 * pitch * (0.82 + 0.18 * np.exp(-t / 0.02)), dur) * expenv(dur, 0.0012, 0.036) * 0.6 * weight
    return lp(sat(tr + body + wood + sub, 1.8), 7000)


def soft_tap(pitch=1.0, dur=0.17):
    """A muted, low wooden tap for hovers."""
    t = T(dur)
    body = osc(330 * pitch * (0.86 + 0.14 * np.exp(-t / 0.008)), dur) * expenv(dur, 0.0012, 0.016) * 0.7
    sub = osc(140 * pitch, dur) * expenv(dur, 0.002, 0.022) * 0.35
    tr = lp(noise(dur), 1600) * expenv(dur, 0.0003, 0.0012) * 0.18
    return lp(sat(body + sub + tr, 1.2), 3500)


def bell(f, dur=1.6, amp=1.0, decay=1.0, bright=1.0):
    x = np.zeros(n(dur))
    for m, a, d in ((1, 1, 1.0), (2.0, 0.42, 0.5), (2.76, 0.28 * bright, 0.32), (5.4, 0.1 * bright, 0.16), (8.9, 0.04 * bright, 0.08)):
        if f * m < 15000:
            x += osc(f * m, dur, phase=g.uniform(0, 6.28)) * expenv(dur, 0.0015, d * dur * 0.45 * decay) * a
    return tail(x * amp, 0.12)


def pad(freqs, dur, attack, release, cutoff=1400, detune=0.0045, kind='tri'):
    x = np.zeros(n(dur))
    for f in freqs:
        for dt in (-detune, 0.0, detune):
            x += osc(f * (1 + dt), dur, kind, phase=g.uniform(0, 6.28))
    return tail(lp(x, cutoff) * bell_env(dur, attack, release) / (len(freqs) * 3), 0.2)


def shaped(dur, rise, fall, p=2.0):
    """Swell envelope: rises over `rise` s, then falls over the rest."""
    x = T(dur)
    up = np.clip(x / max(rise, 1e-6), 0, 1) ** p
    down = np.clip((dur - x) / max(fall, 1e-6), 0, 1) ** 1.5
    return up * down


def whoosh(dur, f0, f1, width=0.9, rise=0.5, color='pink'):
    x = sweep(noise(dur, color), f0, f1, 'bp', width)
    return x * shaped(dur, dur * rise, dur * (1 - rise))


def sub_drop(f0, f1, dur, tau, amp=1.0, attack=0.003):
    return tail(osc(glide(f0, f1, dur, tau=tau * 0.6), dur) * expenv(dur, attack, tau) * amp, 0.15)


def crackle(dur, rate, lo=2000, hi=7000, amp=0.5, seed=1, decay_len=(0.002, 0.012)):
    def make(rg, t):
        L = rg.uniform(*decay_len)
        gr = bp(rg.standard_normal(n(L * 4)), lo, hi) * expenv(L * 4, 0.0002, L)
        return gr * rg.uniform(0.3, 1.0) * amp
    return grains(dur, rate, make, seed)


def pings(dur, rate, f_lo, f_hi, amp=0.3, tau=(0.03, 0.12), seed=2):
    def make(rg, t):
        f = rg.uniform(f_lo(t) if callable(f_lo) else f_lo, f_hi(t) if callable(f_hi) else f_hi)
        L = rg.uniform(*tau)
        return osc(f, L * 5) * expenv(L * 5, 0.0008, L) * rg.uniform(0.3, 1.0) * amp
    return grains(dur, rate, make, seed)


# ------------------------------------------------------------------ the pack

S = {}

# hovers: soft and low
for i, p in enumerate((0.96, 1.0, 1.05), 1):
    S[f'hover{i}'] = (reverb(stereo(soft_tap(p), width=0.6), 0.06, rt=0.35, damp=4000), -13)

# clicks: heavy thocks with small variations
for i, (p, w, b) in enumerate(((0.95, 1.0, 1.0), (1.0, 0.95, 1.05), (1.04, 1.0, 0.95), (0.98, 1.05, 1.0)), 1):
    S[f'click{i}'] = (reverb(stereo(thock(p, w, b), width=0.5), 0.07, rt=0.3, damp=5000), -3)

# typing: lighter thocks
for i, p in enumerate((1.18, 1.26, 1.33), 1):
    S[f'type{i}'] = (reverb(stereo(thock(p, 0.45, 1.1, dur=0.16, body_tau=0.016), width=0.4), 0.05, rt=0.25), -9)

# slider detent
S['slide'] = (stereo(thock(1.45, 0.3, 1.2, dur=0.1, body_tau=0.009)), -12)

# switches: thock + a soft two-note tone
def toggle(up):
    a, b = (196.0, 293.7) if up else (293.7, 196.0)
    tone = mono_mix((bell(a, 0.7, 0.32, 0.5, 0.4), 0.0), (bell(b, 0.8, 0.36, 0.6, 0.4), 0.06))
    return reverb(st_mix(stereo(thock(1.03 if up else 0.97, 0.9), width=0.4), (stereo(lp(tone, 2500), width=0.8), 0.004)), 0.16, rt=0.8, damp=3500)
S['toggle_on'] = (toggle(True), -4)
S['toggle_off'] = (toggle(False), -5)

# modules: thock + a warm short chord
def module(on):
    chord = (261.6, 329.6, 392.0) if on else (220.0, 261.6, 329.6)
    tone = mono_mix(*[(bell(f, 1.1, 0.22, 0.55, 0.5), i * 0.03) for i, f in enumerate(chord)])
    return reverb(st_mix(stereo(thock(1.0 if on else 0.94, 1.0), width=0.4), (stereo(lp(tone, 2800), width=1.0), 0.006)), 0.22, rt=1.1, damp=3200)
S['module_on'] = (module(True), -4)
S['module_off'] = (module(False), -5)

# page swishes: low and airy
S['page1'] = (reverb(st_mix(stereo_pan_env(whoosh(0.32, 180, 950, 1.0, 0.45), -0.25, 0.25), stereo(osc(62, 0.32) * shaped(0.32, 0.12, 0.2) * 0.25)), 0.18, rt=0.9, damp=3000), -8)
S['page2'] = (reverb(st_mix(stereo_pan_env(whoosh(0.34, 220, 1100, 1.0, 0.5), 0.25, -0.25), stereo(osc(58, 0.34) * shaped(0.34, 0.13, 0.21) * 0.25)), 0.18, rt=0.9, damp=3000), -8)

# open / close
S['open'] = (reverb(st_mix(stereo(whoosh(0.5, 160, 1400, 1.0, 0.6), width=1), (stereo(mono_mix((bell(164.8, 1.6, 0.5, 0.8, 0.5), 0), (bell(246.9, 1.6, 0.4, 0.8, 0.5), 0.07)), width=1), 0.22)), 0.3, rt=1.6, damp=2800), -5)
S['close'] = (reverb(st_mix(stereo(whoosh(0.4, 1200, 160, 1.0, 0.35), width=1), (stereo(thock(0.85, 1.0, 0.8)), 0.3)), 0.22, rt=1.0, damp=2600), -6)

# notifications
S['notify_info'] = (reverb(stereo(bell(392.0, 1.4, 0.8, 0.8, 0.6), width=1), 0.3, rt=1.6, damp=3500), -8)
S['notify_success'] = (reverb(stereo(mono_mix((bell(261.6, 2.0, 0.6, 1.0, 0.6), 0), (bell(392.0, 2.0, 0.5, 1.0, 0.6), 0.08), (bell(523.3, 2.0, 0.4, 1.0, 0.6), 0.16), (pad((130.8, 196.0), 1.6, 0.15, 0.9, 900) * 1.2, 0)), width=1), 0.32, rt=2.0, damp=3200), -4)
S['notify_warn'] = (reverb(stereo(mono_mix((thock(0.8, 1.1, 0.8), 0), (bell(220.0, 0.9, 0.5, 0.6, 0.4), 0.0), (thock(0.8, 1.1, 0.8), 0.16), (bell(220.0, 0.9, 0.5, 0.6, 0.4), 0.16)), width=0.6), 0.18, rt=1.0), -5)
S['notify_error'] = (reverb(stereo(mono_mix((sub_drop(120, 70, 0.6, 0.12, 0.9), 0), (thock(0.7, 1.2, 0.7), 0), (bell(185.0, 0.9, 0.35, 0.6, 0.3), 0.02), (bell(196.0, 0.9, 0.35, 0.6, 0.3), 0.02)), width=0.5), 0.2, rt=1.1, damp=2200), -4)
S['bind'] = (reverb(st_mix(stereo(thock(1.05, 0.8)), (stereo(bell(587.3, 1.2, 0.55, 0.8, 0.5), width=1), 0.01)), 0.25, rt=1.3), -6)

# ------------------------------------------------------------------ launcher-only

S['success'] = (reverb(stereo(mono_mix(
    (sub_drop(90, 55, 0.6, 0.15, 0.7), 0),
    (pad((130.8, 196.0, 261.6, 329.6), 2.2, 0.25, 1.3, 1000) * 1.6, 0),
    (bell(523.3, 2.0, 0.45, 1.0, 0.6), 0.14), (bell(784.0, 2.0, 0.32, 1.0, 0.6), 0.26)), width=1), 0.35, rt=2.2, damp=3000), -3)

S['theme'] = (reverb(st_mix(stereo_pan_env(whoosh(0.6, 260, 1500, 1.0, 0.5), -0.4, 0.4),
    (stereo(mono_mix((bell(329.6, 1.6, 0.3, 0.8, 0.5), 0), (bell(493.9, 1.6, 0.25, 0.8, 0.5), 0.08)), width=1), 0.22)), 0.35, rt=1.8, damp=3000), -7)

# Play: a riser into a deep hit and a shimmer
riser = whoosh(0.55, 180, 2600, 1.1, 0.92) * 0.9 + lp(osc(glide(70, 240, 0.55), 0.55, 'saw'), 900) * shaped(0.55, 0.5, 0.05) * 0.35
hit = mono_mix((sub_drop(95, 40, 1.2, 0.3, 1.0), 0), (thock(0.75, 1.3, 0.9), 0), (lp(noise(0.5, 'pink'), 1500) * expenv(0.5, 0.002, 0.08) * 0.4, 0))
shim = mono_mix((bell(659.3, 2.2, 0.35, 1.2, 0.7), 0), (bell(987.8, 2.2, 0.28, 1.2, 0.7), 0.07), (bell(1318.5, 2.2, 0.2, 1.2, 0.7), 0.14))
S['launch'] = (reverb(st_mix(stereo(riser, width=1), (stereo(hit), 0.55), (stereo(shim, width=1), 0.6)), 0.3, rt=2.0, damp=3000), -1.5)

# intro: a deep pad opening with low plucks
bloom = mono_mix((pad((82.4, 123.5, 164.8, 207.7), 2.6, 0.7, 1.4, 1100, kind='saw') * 1.4, 0),
                 (bell(329.6, 1.8, 0.4, 1.0, 0.5), 0.2), (bell(493.9, 1.8, 0.35, 1.0, 0.5), 0.42), (bell(659.3, 1.8, 0.3, 1.0, 0.5), 0.64))
S['bloom'] = (reverb(stereo(bloom, width=1), 0.45, rt=2.6, damp=2600), -5)

# implosion: a reversed swell that sucks into silence
burst = mono_mix((lp(noise(0.25, 'pink'), 3000) * expenv(0.25, 0.001, 0.05), 0), (bell(220, 0.6, 0.5, 0.5, 0.6), 0))
rev = reverb(stereo(burst), 1.0, rt=0.9, damp=4000)[:, :n(0.36)][:, ::-1]
rise = stereo(osc(glide(55, 220, 0.36), 0.36) * shaped(0.36, 0.34, 0.02) * 0.35)
S['implode'] = (st_mix(rev, rise), -4)

# the explosion: a low impact with an echo
def impact(scale=1.0, echo_taps=((0.36, 0.5, 1800), (0.72, 0.31, 1300), (1.08, 0.18, 900), (1.44, 0.1, 650)), rt=2.6, wet=0.24):
    d = 2.6
    sub = sub_drop(58 * scale, 27 * scale, d, 0.75, 1.0)
    punch = sub_drop(125 * scale, 55 * scale, 0.8, 0.22, 0.65)
    crunch = lp(noise(1.2, 'pink'), 1100) * expenv(1.2, 0.002, 0.28) * 0.55
    snap = thock(0.62 * scale, 1.4, 0.8, dur=0.4, body_tau=0.05) * 0.8
    core = sat(mono_mix(sub, punch, crunch, snap), 1.6)
    st = stereo(core, width=1)
    st = echo(st, echo_taps)
    return reverb(st, wet, rt=rt, damp=2300)
S['impact'] = (impact(), -1)

# ------------------------------------------------------------------ install celebrations

# Void: meteors
for i, (f0, f1, pan) in enumerate(((3800, 520, 0.6), (3200, 460, 0.4), (4200, 600, 0.7)), 1):
    w = whoosh(0.6, f0, f1, 0.8, 0.82) + osc(glide(720, 170, 0.6), 0.6) * shaped(0.6, 0.5, 0.1) * 0.12
    S[f'meteor_whoosh{i}'] = (reverb(stereo_pan_env(w, pan, -0.2), 0.12, rt=0.8), -9)
for i, sc in enumerate((1.0, 0.92, 1.08), 1):
    thud = mono_mix(sub_drop(72 * sc, 32 * sc, 1.4, 0.32, 1.0),
                    lp(noise(0.6, 'pink'), 2400) * expenv(0.6, 0.001, 0.07) * 0.65,
                    lp(crackle(0.5, lambda t: 260 * np.exp(-t / 0.12), 900, 4500, 0.35, seed=10 + i), 5000),
                    (pings(1.2, lambda t: 30 * np.exp(-t / 0.5), 1800, 3600, 0.08, seed=20 + i), 0.05))
    S[f'meteor_impact{i}'] = (reverb(stereo(sat(thud, 1.5), width=1), 0.24, rt=1.4, damp=3000), -3)
fin = mono_mix(sub_drop(60, 26, 2.4, 0.7, 1.0), lp(noise(1.0, 'pink'), 1600) * expenv(1.0, 0.002, 0.2) * 0.6,
               (pad((82.4, 123.5, 164.8, 246.9), 2.8, 0.5, 1.8, 1300, kind='saw') * 1.5, 0.15),
               (pings(2.4, lambda t: 40 * np.exp(-t / 0.9), lambda t: 1500, lambda t: 4200, 0.07, seed=31), 0.1))
S['meteor_finale'] = (reverb(echo(stereo(sat(fin, 1.4), width=1), ((0.3, 0.35, 700), (0.6, 0.18, 500))), 0.36, rt=2.8, damp=2600), -1.5)

# Blood Moon: fire
rise_dur = 0.7
roar = sweep(noise(rise_dur, 'brown'), 260, 3200, 'lp') * shaped(rise_dur, 0.6, 0.1) * 1.4
cr = crackle(rise_dur, lambda t: 40 + 500 * t, 1500, 6000, 0.45, seed=41)
rum = osc(glide(48, 90, rise_dur), rise_dur) * shaped(rise_dur, 0.6, 0.1) * 0.4
S['fire_rise'] = (reverb(stereo(sat(mono_mix(roar, cr, rum), 1.3), width=1), 0.18, rt=1.0), -4)
fb = mono_mix(sub_drop(68, 30, 2.0, 0.5, 1.0),
              sweep(noise(1.6, 'pink'), 5000, 260, 'lp') * expenv(1.6, 0.008, 0.45) * 0.9,
              crackle(1.4, lambda t: 900 * np.exp(-t / 0.35), 1200, 7000, 0.5, seed=42))
S['fire_burst'] = (reverb(echo(stereo(sat(fb, 1.5), width=1), ((0.32, 0.28, 600),)), 0.3, rt=2.0, damp=2600), -1.5)
rain = mono_mix(crackle(3.0, lambda t: 70 * np.exp(-t / 1.4) + 4, 1400, 5200, 0.42, seed=43, decay_len=(0.0015, 0.008)),
                lp(noise(3.0, 'pink'), 1800) * expenv(3.0, 0.15, 1.0) * 0.12,
                pings(3.0, lambda t: 12 * np.exp(-t / 1.2), 900, 1900, 0.05, seed=44))
S['ember_rain'] = (reverb(stereo(tail(rain, 0.8), width=1), 0.22, rt=1.4), -3.5)

# Emerald: jade bloom
sw = mono_mix(pad((110.0, 164.8, 220.0), 1.0, 0.85, 0.15, 1500) * 1.4,
              pings(1.0, lambda t: 20 + 60 * t, lambda t: 700 + 1500 * t, lambda t: 1000 + 2400 * t, 0.12, seed=51))
S['jade_swell'] = (reverb(stereo(sw, width=1), 0.4, rt=2.0, damp=3200), -5)
jb = mono_mix(sub_drop(80, 45, 1.0, 0.25, 0.7),
              (bell(220.0, 3.0, 0.5, 1.2, 0.6), 0), (bell(329.6, 3.0, 0.42, 1.2, 0.6), 0.05), (bell(440.0, 3.0, 0.36, 1.2, 0.6), 0.1), (bell(554.4, 3.0, 0.28, 1.2, 0.6), 0.15),
              (pings(2.4, lambda t: 26 * np.exp(-t / 1.0), lambda t: 2400 - 700 * t, lambda t: 3600 - 900 * t, 0.07, seed=52), 0.12))
S['jade_bloom'] = (reverb(stereo(jb, width=1), 0.4, rt=2.6, damp=3000), -2.5)

# Ice: frost
fg = mono_mix(pings(0.8, lambda t: 30 + 400 * t * t, 1300, 3600, 0.22, tau=(0.004, 0.02), seed=61),
              osc(110, 0.8) * shaped(0.8, 0.7, 0.1) * 0.12, hp(noise(0.8), 4000) * shaped(0.8, 0.7, 0.1) * 0.04)
S['frost_grow'] = (reverb(stereo(fg, width=1), 0.28, rt=1.3, damp=5000), -7)
fs = mono_mix(sub_drop(84, 38, 1.0, 0.22, 0.9),
              hp(noise(0.5), 2500) * expenv(0.5, 0.001, 0.05) * 0.5,
              pings(1.8, lambda t: 500 * np.exp(-t / 0.22) + 6, 1800, 6500, 0.24, tau=(0.01, 0.08), seed=62))
S['frost_shatter'] = (reverb(stereo(sat(fs, 1.3), width=1), 0.32, rt=1.8, damp=4500), -2.5)

# Wraith: spectral rush
pd = pad((146.8, 220.0, 293.7, 370.0), 1.9, 0.6, 1.1, 1500) * 1.5
vib = 1 + 0.004 * np.sin(2 * np.pi * 5 * T(1.9))
S['wraith_rush'] = (reverb(st_mix(stereo_pan_env(whoosh(1.2, 380, 1700, 1.0, 0.45), -0.8, 0.8), stereo(pd * vib, width=1)), 0.45, rt=2.4, damp=3000), -4)

# Ghost: phantom rise
gr = mono_mix(sweep(noise(1.6, 'pink'), 280, 900, 'bp', 1.0) * shaped(1.6, 1.0, 0.6) * 0.8,
              (bell(196.0, 2.0, 0.55, 1.2, 0.4), 0.5), (bell(293.7, 2.0, 0.4, 1.2, 0.4), 0.62))
S['ghost_rise'] = (reverb(stereo(gr, width=1), 0.5, rt=2.4, damp=2800), -4)

# Monochrome: ink shock
S['mono_impact'] = (impact(1.1, ((0.3, 0.42, 1600), (0.6, 0.24, 1100), (0.9, 0.12, 800)), rt=1.8, wet=0.22), -1.5)



# Gilded Obsidian: a struck gold bell, sparks racing round the gilded edge, a crown of chimes
gs = mono_mix(sub_drop(70, 34, 1.6, 0.4, 0.9),
              lp(noise(0.3, 'pink'), 3200) * expenv(0.3, 0.0008, 0.025) * 0.55,
              (bell(659.3, 2.8, 0.42, 1.3, 1.5), 0.0), (bell(987.8, 2.8, 0.34, 1.3, 1.5), 0.05),
              (bell(1318.5, 2.6, 0.28, 1.2, 1.5), 0.10), (bell(1975.5, 2.2, 0.2, 1.0, 1.5), 0.15),
              (pings(2.0, lambda t: 55 * np.exp(-t / 0.6), 2600, 6200, 0.06, seed=71), 0.04))
S['gild_strike'] = (reverb(stereo(sat(gs, 1.3), width=1), 0.34, rt=2.4, damp=5200), -1.5)
run_d = 1.1
gr = mono_mix(whoosh(run_d, 380, 3400, 0.85, 0.96) * 0.8,
              pings(run_d, lambda t: 20 + 260 * (t / run_d) ** 2, lambda t: 1400 + 3400 * t / run_d, lambda t: 2200 + 4200 * t / run_d, 0.11, tau=(0.008, 0.03), seed=72),
              osc(glide(220, 880, run_d), run_d) * shaped(run_d, run_d * 0.95, run_d * 0.05) * 0.06)
S['gild_run'] = (reverb(stereo(tail(gr, 0.03), width=1), 0.22, rt=1.2, damp=6000), -6)
cr = mono_mix(sub_drop(82, 41, 1.4, 0.32, 0.7),
              hp(noise(0.4), 3000) * expenv(0.4, 0.0005, 0.04) * 0.35,
              *[(bell(f, 3.2, a, 1.4, 1.6), d) for f, a, d in ((659.3, 0.4, 0), (830.6, 0.34, 0.02), (987.8, 0.32, 0.04), (1318.5, 0.26, 0.07), (1661.2, 0.18, 0.1), (2637.0, 0.12, 0.14))],
              (pad((164.8, 246.9, 329.6), 2.6, 0.08, 1.6, 1500) * 1.3, 0),
              (pings(3.0, lambda t: 40 * np.exp(-t / 1.0) + 3, 2400, 7000, 0.07, tau=(0.02, 0.09), seed=73), 0.1))
S['gild_crown'] = (reverb(stereo(cr, width=1), 0.38, rt=2.8, damp=5200), -1.5)


# ------------------------------------------------------------------ models: picking one, and each one's opening
# Nexus: the warm bloom chord
mn = mono_mix(sub_drop(90, 52, 0.9, 0.22, 0.6), thock(0.9, 1.0),
              (bell(329.6, 2.4, 0.4, 1.1, 0.7), 0.04), (bell(415.3, 2.4, 0.34, 1.1, 0.7), 0.09), (bell(493.9, 2.4, 0.3, 1.1, 0.7), 0.14), (bell(659.3, 2.2, 0.22, 1.0, 0.7), 0.2),
              (pad((164.8, 246.9), 1.8, 0.1, 1.2, 1200), 0))
S['model_nexus'] = (reverb(stereo(mn, width=1), 0.34, rt=2.2, damp=3600), -2)
# Sentinel: a barrier forming, then a deep shield ring
sw_in = sweep(noise(0.45, 'pink'), 300, 1800, 'bp', 1.0) * shaped(0.45, 0.4, 0.05) * 0.6
shield = mono_mix(sub_drop(62, 40, 2.2, 0.8, 1.0), thock(0.7, 1.4, 0.8, dur=0.4, body_tau=0.05),
                  (bell(146.8, 3.2, 0.55, 1.6, 0.35), 0), (bell(220.0, 3.0, 0.38, 1.5, 0.35), 0.01),
                  osc(98, 2.6) * expenv(2.6, 0.01, 0.9) * 0.25 * (1 + 0.3 * np.sin(2 * np.pi * 5.5 * T(2.6))))
S['model_sentinel'] = (reverb(st_mix(stereo(sw_in, width=1), (stereo(shield, width=1), 0.42)), 0.3, rt=2.4, damp=2600), -2)
# Revenant: a blade drawn, then a crimson strike with an echo
scrape = mono_mix(sweep(noise(0.35), 1800, 7000, 'bp', 0.35) * shaped(0.35, 0.3, 0.05) * 0.7, pings(0.35, lambda t: 80 + 300 * t, 3000, 6500, 0.08, tau=(0.004, 0.012), seed=81))
strike = mono_mix(sub_drop(110, 45, 1.2, 0.25, 0.9), hp(noise(0.12), 2500) * expenv(0.12, 0.0004, 0.012) * 0.8,
                  thock(0.8, 1.3, 1.2, dur=0.3), (bell(277.2, 1.6, 0.4, 0.8, 1.2), 0), (bell(329.6, 1.6, 0.32, 0.8, 1.2), 0), (bell(415.3, 1.5, 0.26, 0.8, 1.2), 0))
S['model_revenant'] = (reverb(echo(st_mix(stereo(scrape, width=1), (stereo(sat(strike, 1.6), width=1), 0.33)), ((0.28, 0.32, 2200), (0.56, 0.16, 1500))), 0.24, rt=1.6, damp=4000), -1.5)
# Oblivion: something wakes underneath, then detonates
growl = lp(sat(noise(0.6, 'brown') * 2.0, 2.5), 700) * shaped(0.6, 0.55, 0.05) * 0.8 + osc(glide(38, 74, 0.6), 0.6, 'saw') * shaped(0.6, 0.55, 0.05) * 0.25
det = mono_mix(sub_drop(60, 24, 2.8, 0.8, 1.0), sat(lp(noise(1.4, 'pink'), 1600) * expenv(1.4, 0.002, 0.35), 3.0) * 0.7,
               crackle(1.6, lambda t: 700 * np.exp(-t / 0.4), 900, 6500, 0.5, seed=82),
               (osc(55, 2.0) * expenv(2.0, 0.01, 0.6) * 0.3 + osc(77.8, 2.0) * expenv(2.0, 0.01, 0.6) * 0.22, 0))
S['model_oblivion'] = (reverb(echo(st_mix(stereo(growl, width=1), (stereo(sat(det, 1.8), width=1), 0.58)), ((0.34, 0.4, 900), (0.68, 0.22, 700), (1.02, 0.11, 500))), 0.3, rt=2.8, damp=2200), -1)

# the launcher's openings for the other models: a charge-up and a blast, separately so the blast lands on the visual
S['intro_sentinel_charge'] = (reverb(stereo(mono_mix(sweep(noise(1.2, 'pink'), 120, 900, 'bp', 1.1) * shaped(1.2, 1.1, 0.1) * 0.7,
                                                       osc(glide(45, 90, 1.2), 1.2) * shaped(1.2, 1.1, 0.1) * 0.35), width=1), 0.3, rt=1.6, damp=2400), -5)
S['intro_sentinel_blast'] = (reverb(echo(stereo(mono_mix(sub_drop(58, 30, 3.0, 0.9, 1.0), thock(0.6, 1.5, 0.7, dur=0.5, body_tau=0.07),
                                                       (bell(110.0, 4.0, 0.6, 2.0, 0.35), 0), (bell(164.8, 3.6, 0.45, 1.8, 0.35), 0.02), (bell(220.0, 3.2, 0.3, 1.6, 0.4), 0.04)), width=1),
                                         ((0.32, 0.36, 1200), (0.64, 0.18, 800))), 0.3, rt=3.0, damp=2400), -1)
S['intro_revenant_charge'] = (reverb(stereo(mono_mix(sweep(noise(1.0), 900, 6500, 'bp', 0.4) * shaped(1.0, 0.95, 0.05) * 0.55,
                                                       pings(1.0, lambda t: 30 + 400 * t * t, lambda t: 2000 + 3000 * t, lambda t: 3000 + 4000 * t, 0.08, tau=(0.004, 0.015), seed=83),
                                                       osc(glide(110, 440, 1.0), 1.0, 'saw') * shaped(1.0, 0.95, 0.05) * 0.06), width=1), 0.2, rt=1.2), -5)
S['intro_revenant_blast'] = (reverb(echo(stereo(sat(mono_mix(sub_drop(100, 36, 2.4, 0.5, 1.0), hp(noise(0.15), 2000) * expenv(0.15, 0.0003, 0.015) * 0.9,
                                                            thock(0.7, 1.5, 1.3, dur=0.4), crackle(0.8, lambda t: 400 * np.exp(-t / 0.2), 1500, 7000, 0.4, seed=84),
                                                            (bell(277.2, 2.0, 0.4, 1.0, 1.3), 0), (bell(415.3, 2.0, 0.3, 1.0, 1.3), 0)), 1.7), width=1),
                                         ((0.3, 0.4, 2400), (0.6, 0.2, 1600), (0.9, 0.1, 1000))), 0.26, rt=2.2, damp=3500), -1)
ob_d = 2.2
ob_charge = mono_mix(lp(sat(noise(ob_d, 'brown') * 1.6, 2.2), 900) * shaped(ob_d, ob_d * 0.95, 0.06) ** 1.2 * 0.9,
                     crackle(ob_d, lambda t: 20 + 600 * (t / ob_d) ** 2, 1200, 8000, 0.45, seed=85, decay_len=(0.001, 0.008)),
                     osc(glide(50, 160, ob_d), ob_d, 'saw') * shaped(ob_d, ob_d * 0.95, 0.05) * 0.18,
                     osc(glide(600, 2400, ob_d), ob_d) * shaped(ob_d, ob_d * 0.97, 0.03) * 0.05 * (1 + np.sin(2 * np.pi * 9 * T(ob_d))))
S['intro_oblivion_charge'] = (reverb(stereo(sat(ob_charge, 1.4), width=1), 0.25, rt=1.6, damp=3000), -4)
ob_b = mono_mix(sub_drop(52, 20, 4.0, 1.2, 1.0), sat(lp(noise(2.5, 'pink'), 2200) * expenv(2.5, 0.002, 0.6), 3.2) * 0.85,
                crackle(2.6, lambda t: 900 * np.exp(-t / 0.6) + 5, 800, 7000, 0.55, seed=86),
                (osc(41.2, 3.0) * expenv(3.0, 0.01, 1.0) * 0.35, 0), (osc(58.3, 3.0) * expenv(3.0, 0.01, 0.9) * 0.25, 0),
                thock(0.5, 1.6, 0.7, dur=0.6, body_tau=0.09))
S['intro_oblivion_blast'] = (reverb(echo(stereo(sat(ob_b, 2.0), width=1), ((0.4, 0.5, 800), (0.8, 0.3, 600), (1.2, 0.16, 450), (1.6, 0.08, 350))), 0.34, rt=3.6, damp=2000), -0.5)

# ------------------------------------------------------------------ write
for name, (st, peak) in S.items():
    st = hp(st, 28, order=2)  # remove DC and inaudible rumble
    st = trim(norm(st, peak))
    wav = f'{OUT}/wav/{name}.wav'
    wavfile.write(wav, SR, (np.clip(st.T, -1, 1) * 32767).astype(np.int16))
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', wav, '-c:a', 'libvorbis', '-q:a', '5', f'{OUT}/ogg/{name}.ogg'], check=True)
    mono = (st[0] + st[1]) / 2
    cpeak = {'hover': -8, 'type': -7, 'slide': -8}.get(name.rstrip('0123456789'), peak)   # in-game the quiet ones need a little more
    mono = mono * (10 ** (cpeak / 20) / (np.max(np.abs(mono)) + 1e-12))
    mw = f'{OUT}/mono/{name}.wav'
    wavfile.write(mw, SR, (np.clip(mono, -1, 1) * 32767).astype(np.int16))
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', mw, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '5', f'{OUT}/mono/{name}.ogg'], check=True)
    os.remove(mw)
print(len(S), 'sounds')
