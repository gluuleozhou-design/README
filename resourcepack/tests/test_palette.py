import pytest

from cryo.palette import frost

COLORS = {"grass": (124, 178, 77), "dirt": (134, 96, 67), "stone": (125, 125, 125), "sand": (219, 207, 163),
          "oak": (162, 130, 78), "netherrack": (97, 38, 38), "deepslate": (80, 80, 82)}


@pytest.mark.parametrize("c", COLORS.values(), ids=COLORS)
def test_frost_is_a_small_blue_tint_not_a_repaint(c):
    f = frost(c)
    assert f[2] - f[0] > c[2] - c[0]  # bluer than before
    assert max(abs(a - b) for a, b in zip(f, c)) <= 40
    order = sorted(range(3), key=lambda i: c[i])
    if c[order[2]] - c[order[1]] > 15:
        assert max(range(3), key=lambda i: f[i]) == order[2]  # still the same basic color
