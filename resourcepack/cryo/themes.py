"""The two color versions. Everything is designed in ice blue; lavender turns that blue, and puts a light
haze of purplish white over the world."""
import math
from dataclasses import dataclass


@dataclass(frozen=True)
class Theme:
    name: str
    line: str  # second line in the resource pack menu
    codes: str  # menu colors of the name and the version
    cast: str  # how the light leans, in words
    accent: tuple  # direction in Oklab's a, b plane that gray blocks and the thin lines lean to
    hue: float | None  # what blue is turned to, in degrees; None leaves it
    gray: float  # how strongly gray blocks lean to it, times COOL or COOLER
    wash: float  # how much of that also goes into blocks with a color of their own
    fade: float  # color strength where that wash stops, so wool, gems and concrete keep theirs
    milk: float  # how much purplish white is mixed into blocks
    cream: tuple  # that purplish white
    plants: float  # how much of it goes into the green of each biome
    trim: tuple | None  # color of the lines and tips on grass, and how strong it is, where the theme shows without graying the green
    tint: tuple  # the light on everything
    shimmer: tuple  # red, green, blue strength of the enchantment glint
    spark: tuple  # the same for anchor sparks, which the game multiplies by purple
    icon: tuple  # background of the menu picture, top and bottom


ICE = Theme("Cryo", "Crystal PvP, ice blue", "bd", "cooler", (-0.25, -0.97), None, 1, 0.12, math.inf, 0, (0, 0, 0), 0, None, (0.86, 0.92, 1.0),
            (0.32, 0.5, 0.78), (0.2, 1, 0.6), ((170, 155, 253), (160, 208, 255)))
LAVENDER = Theme("Cryo Lavender", "Crystal PvP, soft lavender", "df", "lavender", (0.375, -0.927), 297, 1.8, 0.45, 0.108, 0.2, (228, 217, 246), 0.28, ((235, 190, 255), 0.6), (0.94, 0.9, 1.0),
                 (0.58, 0.48, 0.8), (0.46, 1, 0.55), ((186, 160, 250), (226, 212, 255)))
THEMES = (ICE, LAVENDER)
