import math

import numpy as np
import pytest

from cryo.palette import COOLER, from_lab, grade, groove, lab, to_oklab

COLORS = {"grass": (124, 178, 77), "dirt": (134, 96, 67), "sand": (219, 207, 163), "oak": (162, 130, 78),
          "netherrack": (97, 38, 38), "brick": (150, 97, 83), "red": (160, 39, 34)}
GRAYS = {"stone": (126, 126, 126), "deepslate": (80, 80, 82), "andesite": (136, 136, 137), "snow": (249, 254, 254)}


def chroma(c):
    return math.hypot(*to_oklab(c)[1:])


@pytest.mark.parametrize("c", COLORS.values(), ids=COLORS)
def test_real_colors_get_richer_and_never_washed_out(c):
    g = grade(c)
    assert chroma(g) > chroma(c) * 1.02
    assert abs(to_oklab(g)[0] - to_oklab(c)[0]) < 0.02  # as light as before
    hue = lambda x: math.degrees(math.atan2(*to_oklab(x)[:0:-1]))
    assert abs(hue(g) - hue(c)) < 8  # and the same color


@pytest.mark.parametrize("c", GRAYS.values(), ids=GRAYS)
def test_grays_turn_a_controlled_blue(c):
    assert 3 <= grade(c)[2] - grade(c)[0] <= 14
    assert 10 <= grade((126, 126, 126), COOLER)[2] - grade((126, 126, 126), COOLER)[0] <= 20


def test_grooves_are_darker_and_lean_blue():
    for c in (*COLORS.values(), *GRAYS.values()):
        L, _, b = to_oklab(c)
        l2, _, b2 = to_oklab(groove(c, 0.06))
        assert l2 < L - 0.03 and b2 < b
    # The lines carry the strong blue, the faces only a hint. Snow is too close to white to hold a strong color
    for c in (GRAYS[n] for n in ("stone", "deepslate", "andesite")):
        assert chroma(groove(c, 0.05)) > 2.5 * chroma(grade(c, COOLER))


def test_array_conversion_matches_and_round_trips():
    c = np.array([*COLORS.values(), *GRAYS.values()], float)
    assert np.abs(from_lab(lab(c)) - c).max() < 0.01
    assert np.abs(lab(c) - np.array([to_oklab(x) for x in c])).max() < 1e-6
    assert np.abs(grade(c) - np.array([grade(x) for x in c])).max() <= 0.51
