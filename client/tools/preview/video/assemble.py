"""Cuts the Wraith film together: normalizes every clip to 1920x1080/30, crossfades them, builds the
soundtrack (each clip's own UI sounds + the music bed, ducked under big moments) and muxes."""
import json, os, subprocess, sys
import numpy as np
from scipy.io import wavfile
sys.path.insert(0, '/home/claude/video')
import snd, music
SR = 48000
REC = '/tmp/rec/'
WORK = '/tmp/vid/'
os.makedirs(WORK, exist_ok=True)
XF = 0.5

# name, kind, trim start, trim end (None = to the end), extra sounds [(t, wav, gain)]
PLAN = [
    ('T-title', 'title', 0, None, [(0.0, 'model_nexus', 0.5), (2.65, 'impact', 0.25)]),
    ('K-launcher', 'card', 0, None, [(0.05, 'page1', 0.25)]),
    ('L-main', 'launcher', 0, None, []),
    ('K-install', 'card', 0, None, [(0.05, 'page2', 0.25)]),
    ('L-gild', 'launcher', 0, None, []),
    ('L-blood', 'launcher', 0, None, []),
    ('L-ice', 'launcher', 0, None, []),
    ('T-models', 'title', 0, None, [(0.15 + i * 0.55, 'model_' + m, 0.32) for i, m in enumerate(['nexus', 'sentinel', 'revenant', 'oblivion'])]),
    ('K-client', 'card', 0, None, [(0.05, 'page1', 0.25)]),
    ('C1', 'client', 0, None, [(0.0, 'model_oblivion', 0.4), (0.8, 'impact', 0.16)]),
    ('C5-rev', 'client', 0, None, [(0.0, 'model_revenant', 0.4)]),
    ('C5-sen', 'client', 0, None, [(0.0, 'model_sentinel', 0.4)]),
    ('C5-nex', 'client', 0, None, [(0.0, 'model_nexus', 0.4)]),
    ('C4', 'client', 0, None, [(0.0, 'model_sentinel', 0.4)]),
    ('K-picker', 'card', 0, None, [(0.05, 'page2', 0.25)]),
    ('C2', 'client', 0, None, []),
    ('K-themes', 'card', 0, None, [(0.05, 'page1', 0.25)]),
    ('C3', 'client', 0, None, []),
    ('T-notes', 'title', 0, None, [(0.6 + i * 0.45, 'hover' + str(i % 3 + 1), 0.35) for i in range(5)]),
    ('T-outro', 'title', 0, None, [(0.0, 'model_oblivion', 0.5), (2.45, 'impact', 0.25)]),
]
CUTS_FROM = {'card', 'title'}  # a boom lands where these begin


def probe(path):
    out = subprocess.check_output(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'json', path])
    return float(json.loads(out)['format']['duration'])


def normalize(name, kind, t0, t1):
    src = REC + name + ('-sound.mp4' if kind == 'launcher' else '.mp4')
    dst = WORK + name + '.mp4'
    dur = probe(src)
    t1 = dur if t1 is None else min(t1, dur)
    if not os.path.exists(dst) or os.path.getmtime(dst) < os.path.getmtime(src):
        if kind == 'launcher':
            # the launcher window fitted to 1080 high, over a blurred, darkened copy of itself
            vf = ('[0:v]split[a][b];[b]scale=1920:-2,crop=1920:1080,boxblur=28:2,eq=brightness=-0.16:saturation=1.2[bg];'
                  '[a]scale=-2:1080[fg];[bg][fg]overlay=(W-w)/2:0,fps=30,format=yuv420p,setsar=1[v]')
        else:
            vf = '[0:v]scale=1920:1080,fps=30,format=yuv420p,setsar=1[v]'
        subprocess.check_call(['nice', 'ffmpeg', '-y', '-loglevel', 'error', '-ss', str(t0), '-to', str(t1), '-i', src,
                               '-filter_complex', vf, '-map', '[v]', '-an', '-c:v', 'libx264', '-preset', 'fast', '-crf', '14', dst])
    return dst, t1 - t0


def audio_for(name, kind, t0, t1, dur, extra):
    if kind == 'launcher':
        tmp = WORK + name + '.wav'
        subprocess.check_call(['ffmpeg', '-y', '-loglevel', 'error', '-ss', str(t0), '-t', str(dur), '-i', REC + name + '-sound.mp4',
                               '-vn', '-ac', '2', '-ar', str(SR), tmp])
        sr, x = wavfile.read(tmp)
        a = (x.astype(np.float64) / 32768.0).T * 0.9
    elif os.path.exists(REC + name + '.snd'):
        a = snd.render_log(REC + name + '.snd', dur, base=5.0 + t0)
    else:
        a = np.zeros((2, int(dur * SR) + 1))
    for t, w, g in extra:
        snd.place(a, snd.wav(w) * g, t)
    return a[:, :int(dur * SR) + 1]


def main():
    plan = [p for p in PLAN if os.path.exists(REC + p[0] + ('-sound.mp4' if p[1] == 'launcher' else '.mp4'))]
    missing = [p[0] for p in PLAN if p not in plan]
    if missing: print('missing clips (left out):', missing)
    segs, starts, t = [], [], 0.0
    for name, kind, t0, t1, extra in plan:
        path, dur = normalize(name, kind, t0, t1)
        segs.append((name, kind, path, dur, t0, t1, extra))
        starts.append(t)
        t += dur - XF
    total = t + XF
    print('film length %.1f s' % total)
    for (name, kind, _, dur, *_), st in zip(segs, starts):
        print('  %6.2f  %-10s %5.2f s' % (st, name, dur))

    # ---- picture: crossfade chain
    args = ['nice', 'ffmpeg', '-y', '-loglevel', 'error']
    for s in segs: args += ['-i', s[2]]
    fc, last = [], '[0:v]'
    for i in range(1, len(segs)):
        off = starts[i]
        trans = 'fadeblack' if segs[i][1] in ('card',) or segs[i - 1][1] in ('card',) else 'fade'
        out = f'[x{i}]'
        fc.append(f'{last}[{i}:v]xfade=transition={trans}:duration={XF}:offset={off:.3f}{out}')
        last = out
    fc.append(f'{last}fade=t=in:st=0:d=0.6,fade=t=out:st={total - 1.2:.3f}:d=1.2[vout]')
    video = WORK + 'film-video.mp4'
    args += ['-filter_complex', ';'.join(fc), '-map', '[vout]', '-c:v', 'libx264', '-preset', 'medium', '-crf', '17',
             '-pix_fmt', 'yuv420p', '-r', '30', video]
    if '--no-video' not in sys.argv:
        subprocess.check_call(args)

    # ---- sound: each clip's own track, crossfaded like the picture
    ui = np.zeros((2, int(total * SR) + SR))
    for (name, kind, path, dur, t0, t1, extra), st in zip(segs, starts):
        a = audio_for(name, kind, t0, t1, dur, extra)
        n = a.shape[1]; f = int(XF * SR)
        env = np.ones(n); env[:f] = np.linspace(0, 1, f) if st > 0 else 1; env[-f:] = np.minimum(env[-f:], np.linspace(1, 0, f))
        snd.place(ui, a * env, st)
    cuts = [st for (name, kind, *_), st in zip(segs, starts) if kind in CUTS_FROM and st > 0]
    quiet = [(st, st + d) for (name, kind, _, d, *_), st in zip(segs, starts) if kind == 'card']
    bed = music.bed(total + 1, cuts, quiet)
    bed = np.pad(bed, ((0, 0), (0, max(0, ui.shape[1] - bed.shape[1]))))[:, :ui.shape[1]]
    # duck the music under loud UI moments (intros, celebrations)
    lvl = np.abs(ui).max(axis=0)
    k = int(0.05 * SR)
    env = np.convolve(lvl, np.ones(k) / k, mode='same')
    env = np.maximum.accumulate(env[::-1])[::-1] * 0 + env  # keep simple: no look-ahead
    duck = 1.0 / (1.0 + 2.2 * np.clip(env / 0.25, 0, 1.5))
    bed_level = 0.55 / max(1e-9, np.max(np.abs(bed)))
    mix = ui + bed * bed_level * duck
    end = int(total * SR)
    mix = mix[:, :end]
    fo = int(1.5 * SR); mix[:, -fo:] *= np.linspace(1, 0, fo)
    mix = np.tanh(mix * 1.1) / np.tanh(1.1)
    mix *= 0.93 / max(1e-9, np.max(np.abs(mix)))
    snd.save(WORK + 'film-audio.wav', mix)
    final = sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('--') else '/tmp/vid/Wraith-1.7-film.mp4'
    subprocess.check_call(['ffmpeg', '-y', '-loglevel', 'error', '-i', video, '-i', WORK + 'film-audio.wav', '-c:v', 'copy',
                           '-c:a', 'aac', '-b:a', '224k', '-shortest', '-movflags', '+faststart', final])
    json.dump({'starts': starts, 'segs': [(s[0], s[3]) for s in segs]}, open(WORK + 'timeline.json', 'w'))
    print('wrote', final)


if __name__ == '__main__':
    main()
