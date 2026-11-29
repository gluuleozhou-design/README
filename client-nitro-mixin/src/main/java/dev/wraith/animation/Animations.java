package dev.wraith.animation;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;

/** Global animation tuning, driven by the Animations settings tab. */
public final class Animations {
    private Animations() {}

    public static float speed() {
        ClientSettings s = WraithClient.settingsOrNull();
        if (s == null) return 1f;
        if (s.reduceMotion.get()) return 25f;
        return s.animationSpeed.getFloat();
    }

    public static float scaled(float durationMs) { return durationMs / speed(); }

    public static boolean reducedMotion() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s != null && s.reduceMotion.get();
    }
}
