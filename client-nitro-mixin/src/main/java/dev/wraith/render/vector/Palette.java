package dev.wraith.render.vector;

/**
 * The tones a filled icon is painted with, all made from one colour so icons follow the theme:
 * a lit tone, the colour itself, two shadow tones that lean towards the panel behind, and a glint.
 */
public final class Palette {
    public static final int LIGHT = 0, BASE = 1, SHADE = 2, DEEP = 3, GLINT = 4, COUNT = 5;

    private Palette() {}

    /**
     * @param color  the icon colour (its alpha is kept for every tone)
     * @param shadow what shadows lean towards (the panel colour)
     */
    public static int[] tones(int color, int shadow, int[] out) {
        out[LIGHT] = mix(color, 0xFFFFFFFF, 0.30f);
        out[BASE] = color;
        out[SHADE] = mix(color, shadow, 0.36f);
        out[DEEP] = mix(color, shadow, 0.62f);
        out[GLINT] = mix(color, 0xFFFFFFFF, 0.78f);
        return out;
    }

    /** RGB of {@code a} moved towards {@code b} by {@code t}, keeping {@code a}'s alpha. */
    public static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t));
        int g = Math.round(((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t));
        int bl = Math.round((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * t));
        return (a & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }
}
