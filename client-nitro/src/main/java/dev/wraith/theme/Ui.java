package dev.wraith.theme;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;

/**
 * Shared layout constants. Radii follow a strict hierarchy (window &gt; panel &gt; card &gt;
 * control &gt; chip) and are scaled by the Roundness setting.
 */
public final class Ui {
    public static final float R_WINDOW = 10f;
    public static final float R_PANEL = 8f;
    public static final float R_CARD = 6f;
    public static final float R_CONTROL = 4.5f;
    public static final float R_CHIP = 3.5f;

    public static final float PAD = 10f;
    public static final float GAP = 6f;

    private Ui() {}

    public static float r(float base) {
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null ? base : base * s.roundness();
    }

    public static Theme theme() {
        WraithClient w = WraithClient.get();
        return w == null ? Themes.builtIn().get(0) : w.themes().get();
    }
}
