package dev.wraith.gui.widget;

import dev.wraith.animation.Smooth;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.setting.NumberSetting;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;

/** Slider track + knob for a {@link NumberSetting}. The owner routes mouse events to it. */
public final class Slider {
    private final NumberSetting setting;
    private final Smooth shown = new Smooth(-1f, 22f);
    private final Smooth hover = new Smooth(0f, 18f);
    private boolean dragging;
    private float tx, tw, ty;

    public Slider(NumberSetting setting) { this.setting = setting; }

    public boolean isDragging() { return dragging; }

    /** Draws the track centred on {@code cy}. {@code hot} widens the knob (hover or drag). */
    public void render(DrawContext ctx, Theme t, float x, float cy, float w, boolean hot, float dt) {
        tx = x;
        tw = w;
        ty = cy;
        float f = setting.fraction();
        if (shown.get() < 0f) shown.set(f);
        float v = dragging ? shown.update(f, dt * 2f) : shown.update(f, dt);
        float hv = hover.update(hot || dragging ? 1f : 0f, dt);
        float th = 3f;
        float kx = x + w * v;
        float kr = 3.3f + hv * 0.8f;
        Render2D.batch(ctx, () -> {
            Render2D.round(ctx, x, cy - th / 2f, w, th, th / 2f, ColorUtil.withAlpha(t.text, 0.10f));
            if (kx - x > 0.5f) {
                GlowRenderer.glow(ctx, x, cy - th / 2f, kx - x, th, th / 2f, 4f, ColorUtil.withAlpha(t.accent, 0.3f));
                Render2D.round(ctx, x, cy - th / 2f, kx - x, th, th / 2f, th / 2f, th / 2f, th / 2f, t.accentDeep, t.accent, false);
            }
            GlowRenderer.glow(ctx, kx - kr, cy - kr, kr * 2f, kr * 2f, kr, 3f + hv * 3f, ColorUtil.withAlpha(t.accent, 0.3f + 0.25f * hv));
            Render2D.shadow(ctx, kx - kr, cy - kr, kr * 2f, kr * 2f, kr, 2.5f, ColorUtil.withAlpha(0xFF000000, 0.35f));
            Render2D.circle(ctx, kx, cy, kr, 0xFFFFFFFF);
            Render2D.circle(ctx, kx, cy, kr * 0.42f, ColorUtil.withAlpha(t.accent, 0.9f * hv));
        });
    }

    public boolean hit(double mx, double my) {
        return mx >= tx - 4 && mx <= tx + tw + 4 && my >= ty - 6 && my <= ty + 6;
    }

    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !hit(mx, my)) return false;
        dragging = true;
        update(mx);
        return true;
    }

    public void mouseDragged(double mx) {
        if (dragging) update(mx);
    }

    public void release() { dragging = false; }

    private void update(double mx) {
        double before = setting.get();
        setting.setFraction(MathUtil.clamp((float) ((mx - tx) / Math.max(1f, tw)), 0f, 1f));
        if (setting.get() != before) dev.wraith.gui.UiSounds.slide(setting.fraction()); // each step, pitched by the knob
    }
}
