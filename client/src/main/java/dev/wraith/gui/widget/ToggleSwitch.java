package dev.wraith.gui.widget;

import dev.wraith.WraithClient;
import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.animation.Smooth;
import dev.wraith.gui.GuiState;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Animated on/off switch. Holds only animation state: the owner passes the current value in
 * every frame, so the switch can never disagree with the setting it shows.
 */
public final class ToggleSwitch {
    private final Smooth knob = new Smooth(0f, 16f);
    private final Smooth hover = new Smooth(0f, 18f);
    private final Animation pulse = new Animation(1f, 520f, Ease.OUT_CUBIC);
    private boolean last;
    private boolean initialised;

    public void render(DrawContext ctx, Theme t, float x, float y, float w, float h, boolean on, boolean hovered, float dt) {
        if (!initialised) {
            knob.set(on ? 1f : 0f);
            last = on;
            initialised = true;
        }
        float r = h / 2f;
        float kr = r - 1.6f;
        if (on != last) {
            last = on;
            if (on) {
                pulse.play(0f, 1f);
                boolean sparks = WraithClient.settingsOrNull() == null || WraithClient.settingsOrNull().toggleSparks.get();
                if (sparks && GuiState.particles != null) {
                    GuiState.particles.burst(x + w - r, y + r, 10, t.glow, 55f);
                }
            }
        }
        float k = knob.update(on ? 1f : 0f, dt);
        float hv = hover.update(hovered ? 1f : 0f, dt);
        float kx = x + r + k * (w - h);
        float ky = y + r;
        float p = pulse.get();

        int offTrack = ColorUtil.withAlpha(t.text, 0.09f + 0.04f * hv);
        int onFrom = t.accentDeep, onTo = t.accent;
        Render2D.batch(ctx, () -> {
            if (k > 0.01f) GlowRenderer.glow(ctx, x, y, w, h, r, 6f, ColorUtil.withAlpha(t.accent, 0.35f * k));
            Render2D.round(ctx, x, y, w, h, r, r, r, r, offTrack, offTrack, true);
            if (k > 0.01f) {
                Render2D.pushAlpha(k);
                Render2D.round(ctx, x, y, w, h, r, r, r, r, onFrom, onTo, false);
                Render2D.popAlpha();
            }
            Render2D.outline(ctx, x, y, w, h, r, 1f, ColorUtil.withAlpha(t.text, 0.10f * (1f - k) + 0.12f * k));
            if (p < 1f) {
                Render2D.ring(ctx, kx, ky, kr + 1f + p * 6f, 1f, ColorUtil.withAlpha(t.glow, 0.6f * (1f - p)));
            }
            int knobColor = ColorUtil.lerp(ColorUtil.lerp(t.textSecondary, t.text, hv * 0.5f), 0xFFFFFFFF, k);
            Render2D.shadow(ctx, kx - kr, ky - kr, kr * 2f, kr * 2f, kr, 2.5f, ColorUtil.withAlpha(0xFF000000, 0.3f));
            Render2D.circle(ctx, kx, ky, kr + hv * 0.3f, knobColor);
        });
    }
}
