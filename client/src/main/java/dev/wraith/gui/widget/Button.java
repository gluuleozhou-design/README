package dev.wraith.gui.widget;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.UiSounds;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.function.Supplier;

/** Rounded button in three weights: primary (accent), secondary (glass) and danger. */
public final class Button extends Widget {
    public enum Kind { PRIMARY, SECONDARY, DANGER, GHOST }

    private Supplier<String> label;
    private final Icon icon;
    private Kind kind;
    private final Runnable action;
    private final Smooth hover = new Smooth(0f, 18f);
    private final UiSounds.Hover hoverTick = new UiSounds.Hover();
    private final Smooth press = new Smooth(0f, 30f);
    private boolean enabled = true;

    public Button(String label, Icon icon, Kind kind, Runnable action) {
        this.label = () -> label;
        this.icon = icon;
        this.kind = kind;
        this.action = action;
    }

    public Button label(Supplier<String> label) {
        this.label = label;
        return this;
    }

    public void setKind(Kind k) { kind = k; }

    public void setEnabled(boolean e) { enabled = e; }

    /** Width this button wants for its content. */
    public float preferredWidth() {
        String l = label.get();
        float w = l.isEmpty() ? 0f : FontRenderer.width(l, FontStyle.LABEL);
        if (icon != null) w += l.isEmpty() ? 9f : 13f;
        return w + 16f;
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        hoverTick.update(enabled && hovered(mx, my));
        float hv = hover.update(enabled && hovered(mx, my) ? 1f : 0f, dt);
        float pr = press.update(0f, dt);
        float r = Ui.r(Ui.R_CONTROL);
        float inset = pr * 0.6f;
        float bx = x + inset, by = y + inset, bw = w - inset * 2f, bh = h - inset * 2f;
        int fg;
        Render2D.pushAlpha(enabled ? 1f : 0.45f);
        switch (kind) {
            case PRIMARY -> {
                Render2D.batch(ctx, () -> {
                    GlowRenderer.glow(ctx, bx, by, bw, bh, r, 7f, ColorUtil.withAlpha(t.accent, 0.18f + 0.22f * hv));
                    Render2D.round(ctx, bx, by, bw, bh, r, r, r, r, ColorUtil.lerp(t.accentDeep, t.accent, 0.15f * hv), ColorUtil.brighten(t.accent, 0.1f * hv), false);
                    Render2D.outline(ctx, bx, by, bw, bh, r, 1f, ColorUtil.withAlpha(0xFFFFFFFF, 0.25f), ColorUtil.withAlpha(0xFFFFFFFF, 0.05f), true);
                });
                fg = ColorUtil.lerp(t.background, 0xFF06080C, 0.5f);
            }
            case DANGER -> {
                Render2D.batch(ctx, () -> {
                    Render2D.round(ctx, bx, by, bw, bh, r, ColorUtil.withAlpha(t.danger, 0.12f + 0.12f * hv));
                    Render2D.outline(ctx, bx, by, bw, bh, r, 1f, ColorUtil.withAlpha(t.danger, 0.35f + 0.3f * hv));
                });
                fg = ColorUtil.lerp(t.danger, 0xFFFFFFFF, 0.25f * hv);
            }
            case GHOST -> {
                if (hv > 0.01f) Render2D.round(ctx, bx, by, bw, bh, r, ColorUtil.withAlpha(t.text, 0.06f * hv));
                fg = ColorUtil.lerp(t.textSecondary, t.text, hv);
            }
            default -> {
                Render2D.batch(ctx, () -> {
                    Render2D.round(ctx, bx, by, bw, bh, r, ColorUtil.withAlpha(t.raised, 0.9f));
                    if (hv > 0.01f) Render2D.round(ctx, bx, by, bw, bh, r, ColorUtil.withAlpha(t.accent, 0.08f * hv));
                    Render2D.outline(ctx, bx, by, bw, bh, r, 1f, ColorUtil.withAlpha(t.accent, 0.14f + 0.26f * hv));
                });
                fg = ColorUtil.lerp(t.textSecondary, t.text, 0.4f + 0.6f * hv);
            }
        }
        String l = label.get();
        float cw = (l.isEmpty() ? 0f : FontRenderer.width(l, FontStyle.LABEL)) + (icon != null ? (l.isEmpty() ? 9f : 13f) : 0f);
        float cx = x + (w - cw) / 2f;
        float cy = y + h / 2f;
        if (icon != null) {
            IconRenderer.draw(ctx, icon, cx, cy - 4.5f, 9f, fg);
            cx += l.isEmpty() ? 9f : 13f;
        }
        if (!l.isEmpty()) FontRenderer.drawV(ctx, l, cx, cy, fg, FontStyle.LABEL);
        Render2D.popAlpha();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!enabled || button != 0 || !hovered(mx, my)) return false;
        press.set(1f);
        UiSounds.click();
        action.run();
        return true;
    }
}
