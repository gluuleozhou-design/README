package dev.wraith.render;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/** Glow that honours the user's glow settings (strength slider, on/off switch). */
public final class GlowRenderer {
    private GlowRenderer() {}

    public static float strength() {
        ClientSettings s = WraithClient.settingsOrNull();
        if (s == null) return 1f;
        if (!s.glowEffects.get()) return 0f;
        return s.glowStrength.getFloat();
    }

    public static void glow(DrawContext ctx, float x, float y, float w, float h, float r, float spread, int color) {
        float k = strength();
        if (k <= 0.001f) return;
        Render2D.glow(ctx, x, y, w, h, r, spread * (0.6f + 0.4f * Math.min(k, 1.5f)), ColorUtil.mulAlpha(color, Math.min(1f, k)));
    }

    public static void dot(DrawContext ctx, float cx, float cy, float radius, float halo, int color) {
        float k = strength();
        Render2D.glowDot(ctx, cx, cy, radius, k <= 0.001f ? 0f : halo * Math.min(1.5f, k), color);
    }
}
