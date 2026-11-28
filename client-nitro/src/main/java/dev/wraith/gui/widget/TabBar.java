package dev.wraith.gui.widget;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.UiSounds;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.List;
import java.util.function.IntConsumer;

/** Segmented control with a highlight that glides to the selected tab. */
public final class TabBar extends Widget {
    private final List<String> tabs;
    private int selected;
    private final IntConsumer onSelect;
    private final Smooth pillX = new Smooth(-1f, 16f);
    private final Smooth pillW = new Smooth(0f, 16f);
    private final float[] hover;
    private final UiSounds.HoverIndex hoverTick = new UiSounds.HoverIndex();

    public TabBar(List<String> tabs, int selected, IntConsumer onSelect) {
        this.tabs = tabs;
        this.selected = selected;
        this.onSelect = onSelect;
        this.hover = new float[tabs.size()];
    }

    public int getSelected() { return selected; }

    public void select(int i) {
        if (i < 0 || i >= tabs.size() || i == selected) return;
        selected = i;
        onSelect.accept(i);
    }

    private float segW() { return (w - 4f) / tabs.size(); }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float r = Ui.r(Ui.R_CONTROL + 1f);
        float sw = segW();
        float targetX = x + 2f + sw * selected;
        if (pillX.get() < 0f) {
            pillX.set(targetX);
            pillW.set(sw);
        }
        float px = pillX.update(targetX, dt), pw = pillW.update(sw, dt);
        float ir = Math.max(0f, r - 2f);
        Render2D.batch(ctx, () -> {
            Render2D.round(ctx, x, y, w, h, r, ColorUtil.withAlpha(t.background, 0.65f));
            Render2D.outline(ctx, x, y, w, h, r, 1f, ColorUtil.withAlpha(t.text, 0.07f));
            GlowRenderer.glow(ctx, px, y + 2f, pw, h - 4f, ir, 5f, ColorUtil.withAlpha(t.accent, 0.25f));
            Render2D.round(ctx, px, y + 2f, pw, h - 4f, ir, ir, ir, ir, ColorUtil.withAlpha(t.accentDeep, 0.85f), ColorUtil.withAlpha(t.accent, 0.85f), false);
        });
        int over = -1;
        for (int i = 0; i < tabs.size(); i++) {
            float sx = x + 2f + sw * i;
            boolean hv = mx >= sx && mx < sx + sw && my >= y && my < y + h;
            if (hv && i != selected) over = i;
            hover[i] += ((hv ? 1f : 0f) - hover[i]) * Math.min(1f, dt * 16f);
            float centre = sx + sw / 2f;
            // How much of the moving highlight covers this tab decides its text colour.
            float cover = Math.max(0f, 1f - Math.abs((px + pw / 2f) - centre) / Math.max(1f, sw));
            int c = ColorUtil.lerp(ColorUtil.lerp(t.textMuted, t.text, hover[i]), 0xFFFFFFFF, cover);
            String label = FontRenderer.trim(tabs.get(i), sw - 6f, FontStyle.SMALL);
            FontRenderer.drawCentered(ctx, label, centre, y + h / 2f, c, FontStyle.SMALL);
        }
        hoverTick.update(over);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !hovered(mx, my)) return false;
        int i = (int) ((mx - x - 2f) / segW());
        if (i >= 0 && i < tabs.size() && i != selected) {
            UiSounds.page();
            select(i);
        }
        return true;
    }
}
