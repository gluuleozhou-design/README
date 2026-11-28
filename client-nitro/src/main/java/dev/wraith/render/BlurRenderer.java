package dev.wraith.render;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Frosted-glass surfaces. The real blur comes from Minecraft's own menu blur (applied once per
 * frame by the screen); this class draws the tinted glass layers on top of it, which also looks
 * right when blur is disabled.
 */
public final class BlurRenderer {
    private BlurRenderer() {}

    public static boolean blurEnabled() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null || s.blur.get();
    }

    public static float panelOpacity() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null ? 0.9f : s.panelOpacity.getFloat();
    }

    /**
     * A glass panel: tinted body with a slight vertical gradient, a frosted rim highlight along
     * the top edge and a hairline border.
     */
    public static void glass(DrawContext ctx, Theme t, float x, float y, float w, float h, float r, float opacity) {
        float o = Math.max(0f, Math.min(1f, opacity));
        int top = ColorUtil.withAlpha(ColorUtil.lerp(t.surface, t.raised, 0.35f), o);
        int bottom = ColorUtil.withAlpha(t.background, Math.min(1f, o + 0.04f));
        Render2D.batch(ctx, () -> {
            Render2D.roundGradient(ctx, x, y, w, h, r, top, bottom, true);
            // Frost rim: a faint light gradient hugging the top edge.
            Render2D.outline(ctx, x, y, w, h, r, 1f, ColorUtil.withAlpha(t.text, 0.10f), ColorUtil.withAlpha(t.text, 0.025f), true);
        });
    }
}
