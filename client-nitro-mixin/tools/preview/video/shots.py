"""Stills for the v1.7 delivery: full-resolution frames from the recorded clips."""
import subprocess, os, sys
OUT = '/tmp/shots/'
os.makedirs(OUT, exist_ok=True)
R = '/tmp/rec/'
SHOTS = [
    # (file, clip, time s)
    ('01-title.png', 'T-title', 6.5),
    ('02-four-models.png', 'T-models', 7.4),
    ('03-launcher-oblivion-intro.png', 'L-main', 0.8),
    ('04-launcher-oblivion-crown.png', 'L-main', 1.8),
    ('05-launcher-home.png', 'L-main', 3.4),
    ('06-launcher-picker-sentinel.png', 'L-main', 14.2),
    ('07-launcher-picker-revenant.png', 'L-main', 17.6),
    ('08-launcher-picker-oblivion.png', 'L-main', 21.4),
    ('09-launcher-themes.png', 'L-main', 33.0),
    ('10-launcher-install-gilded-revenant.png', 'L-gild', None),
    ('11-launcher-install-blood-moon-sentinel.png', 'L-blood', None),
    ('12-launcher-install-ice-nexus.png', 'L-ice', None),
    ('13-client-oblivion-intro-charge.png', 'C1', 0.35),
    ('14-client-oblivion-intro-burst.png', 'C1', 0.62),
    ('15-client-oblivion-menu.png', 'C1', 4.6),
    ('16-client-revenant-intro-blood-moon.png', 'C5-rev', 0.95),
    ('17-client-sentinel-intro-ice.png', 'C5-sen', 0.6),
    ('18-client-nexus-intro-emerald.png', 'C5-nex', 0.95),
    ('19-client-picker-sentinel.png', 'C2', 6.0),
    ('20-client-picker-revenant.png', 'C2', 9.5),
    ('21-client-picker-oblivion.png', 'C2', 13.0),
    ('22-client-picker-nexus.png', 'C2', 18.8),
    ('23-client-gilded-sentinel-intro.png', 'C4', 0.6),
    ('24-client-gilded-menu.png', 'C4', 2.6),
    ('25-client-gilded-oblivion.png', 'C4', 8.6),
    ('26-client-themes-blood-moon.png', 'C3', 10.7),
    ('27-client-themes-gilded.png', 'C3', 13.6),
    ('28-outro.png', 'T-outro', 7.2),
]
for f, clip, t in SHOTS:
    src = R + clip + '.mp4'
    if not os.path.exists(src): print('missing', clip); continue
    if t is None:  # the celebration's peak: 1.9 s after the click, found from the log
        t = float(open(R + clip + '.click').read()) + 1.6 if os.path.exists(R + clip + '.click') else 8.0
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-ss', str(t), '-i', src, '-frames:v', '1', OUT + f], check=True)
    print(f)
