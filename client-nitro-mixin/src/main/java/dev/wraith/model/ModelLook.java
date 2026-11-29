package dev.wraith.model;

import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;

/**
 * Each model's colour is a shade of your theme's own: Nexus the theme's colour as it is,
 * Sentinel a lighter, softer shade, Revenant a deeper, richer one and Oblivion the deepest and
 * most intense. So the lotus, the picker and the tags always belong to the theme you chose.
 * (The launcher's {@code lotus.js} shades with the same numbers.)
 */
public final class ModelLook {
    private ModelLook() {}

    /** Saturation scale, brightness scale and how far towards white, per model. */
    private static final float[][] SHADE = {
            {1.00f, 1.00f, 0.00f}, // Nexus
            {0.85f, 1.00f, 0.18f}, // Sentinel: lighter
            {1.12f, 0.86f, 0.00f}, // Revenant: deeper
            {1.22f, 0.74f, 0.00f}, // Oblivion: deepest
    };

    /** {@code base} as model {@code m} wears it. */
    public static int shade(int base, Model m) {
        float[] k = SHADE[m.ordinal()];
        if (k[0] == 1f && k[1] == 1f && k[2] == 0f) return base;
        float[] hsv = ColorUtil.toHsv(base);
        float s = Math.min(1f, hsv[1] * k[0]);
        float v = Math.min(1f, hsv[2] * k[1]);
        int c = ColorUtil.fromHsv(hsv[0], s, v, ColorUtil.alpha(base));
        return k[2] > 0f ? ColorUtil.lerp(c, (c & 0xFF000000) | 0xFFFFFF, k[2]) : c;
    }

    /** The model's shade of the theme's accent. */
    public static int shade(Theme t, Model m) { return shade(t.accent | 0xFF000000, m); }

    /** The model's shade of the theme's glow (lighter models glow paler, deeper ones hotter). */
    public static int glow(Theme t, Model m) { return shade(t.glow | 0xFF000000, m); }
}
