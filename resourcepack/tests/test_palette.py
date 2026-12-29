import colorsys

from cryo.palette import lightness, tone

GRASS, DIRT, STONE, SAND = (124, 178, 77), (134, 96, 67), (125, 125, 125), (219, 207, 163)


def hue(c):
    return colorsys.rgb_to_hls(*[x / 255 for x in c])[0] * 360


def test_greens_go_light_blue_and_browns_go_lavender():
    assert 200 <= hue(tone(GRASS)) <= 240
    assert 235 <= hue(tone(DIRT)) <= 270
    assert hue(tone(GRASS)) < hue(tone(STONE)) < hue(tone(DIRT))


def test_tone_keeps_light_materials_lighter_than_dark_ones():
    order = [(42, 36, 41), (80, 80, 82), STONE, SAND]
    out = [lightness(tone(c)) for c in order]
    assert out == sorted(out) and len(set(out)) == 4


def test_palette_is_saturated():
    for c in (GRASS, DIRT, STONE):
        r, g, b = tone(c)
        assert b - min(r, g) >= 45
