package dev.wraith.hud.elements;

import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.hud.HudElement;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.Render2D;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * A compact "label + live value" pill. The value uses the monospace face so numbers don't
 * jitter as they change.
 */
public abstract class StatElement extends HudElement {
    protected static final float H = 13f;
    protected static final float PAD = 5f;

    public final BooleanSetting background = add(new BooleanSetting("Background", "Glass pill behind the text", true));
    public final BooleanSetting showLabel = add(new BooleanSetting("Label", "Show the name before the value", true));
    public final BooleanSetting dot = add(new BooleanSetting("Status dot", "Small glowing accent dot", true));

    protected StatElement(String id, String name, String description, Icon icon, boolean visible,
                          AnchorX ax, AnchorY ay, float ox, float oy) {
        super(id, name, description, icon, visible, ax, ay, ox, oy);
    }

    protected abstract String label();

    protected abstract String value();

    /** Optional accent override for the value (e.g. green/red ping). */
    protected int valueColor(Theme t) { return t.text; }

    private float contentWidth() {
        float w = 0f;
        if (dot.get()) w += 6f;
        if (showLabel.get()) w += FontRenderer.width(label(), FontStyle.SMALL) + 4f;
        w += FontRenderer.width(value(), FontStyle.MONO);
        return w;
    }

    @Override
    public void measure(boolean editor) {
        width = contentWidth() + PAD * 2f;
        height = H;
    }

    @Override
    public void render(DrawContext ctx, Theme t, float dt, boolean editor) {
        float r = Ui.r(4.5f);
        if (background.get()) {
            Render2D.batch(ctx, () -> {
                Render2D.shadow(ctx, 0, 0, width, height, r, 6f, ColorUtil.withAlpha(0xFF000000, 0.22f));
                Render2D.roundGradient(ctx, 0, 0, width, height, r, ColorUtil.withAlpha(t.raised, 0.78f),
                        ColorUtil.withAlpha(t.background, 0.82f), true);
                Render2D.outline(ctx, 0, 0, width, height, r, 1f, ColorUtil.withAlpha(t.text, 0.09f), ColorUtil.withAlpha(t.text, 0.03f), true);
            });
        }
        float x = PAD;
        float cy = H / 2f;
        if (dot.get()) {
            GlowRenderer.dot(ctx, x + 1.5f, cy, 1.4f, 3.5f, t.accent);
            x += 6f;
        }
        if (showLabel.get()) {
            x += FontRenderer.drawV(ctx, label(), x, cy, t.textMuted, FontStyle.SMALL) + 4f;
        }
        FontRenderer.drawV(ctx, value(), x, cy, valueColor(t), FontStyle.MONO);
    }
}
