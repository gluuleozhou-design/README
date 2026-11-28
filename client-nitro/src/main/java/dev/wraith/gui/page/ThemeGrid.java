package dev.wraith.gui.page;

import dev.wraith.WraithClient;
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

import java.util.List;

/** Theme picker: each tile is a miniature of the menu painted in that palette. */
final class ThemeGrid extends Block {
    private static final float TILE_H = 78f, GAP = 6f;
    private int cols = 3;
    private final Smooth[] hover;
    private final dev.wraith.gui.UiSounds.HoverIndex hoverTick = new dev.wraith.gui.UiSounds.HoverIndex();

    ThemeGrid() {
        hover = new Smooth[WraithClient.get().themes().getThemes().size()];
        for (int i = 0; i < hover.length; i++) hover[i] = new Smooth(0f, 16f);
    }

    private List<Theme> themes() { return WraithClient.get().themes().getThemes(); }

    @Override
    float measure(float width, float dt) {
        cols = Math.max(2, (int) ((width + GAP) / 128f));
        int rows = (themes().size() + cols - 1) / cols;
        return rows * TILE_H + (rows - 1) * GAP;
    }

    private float tileW() { return (w - (cols - 1) * GAP) / cols; }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme live = Ui.theme();
        Theme selected = WraithClient.get().themes().getTarget();
        float tw = tileW();
        float r = Ui.r(Ui.R_CARD);
        List<Theme> list = themes();
        int over = -1;
        for (int i = 0; i < list.size(); i++) {
            Theme th = list.get(i);
            float tx = x + (i % cols) * (tw + GAP), ty = y + (i / cols) * (TILE_H + GAP);
            boolean hv = mx >= tx && mx < tx + tw && my >= ty && my < ty + TILE_H;
            if (hv) over = i;
            float ho = hover[i].update(hv ? 1f : 0f, dt);
            boolean sel = th == selected;
            float pw = tw - 16f, ph = 40f, px = tx + 8f, py = ty + 8f;
            Render2D.batch(ctx, () -> {
                if (sel) GlowRenderer.glow(ctx, tx, ty, tw, TILE_H, r, 8f, ColorUtil.withAlpha(th.accent, 0.3f));
                Render2D.round(ctx, tx, ty, tw, TILE_H, r, ColorUtil.withAlpha(live.background, 0.6f));
                // miniature: window, sidebar, selected pill, two rows with switches
                float mr = Ui.r(3.5f);
                Render2D.roundGradient(ctx, px, py, pw, ph, mr, th.surface, th.background, true);
                Render2D.round(ctx, px, py, pw * 0.3f, ph, mr, 0f, 0f, mr, th.background, th.background, true);
                Render2D.round(ctx, px + 3f, py + 5f, pw * 0.3f - 6f, 6f, 2f, 2f, 2f, 2f, th.accentDeep, th.accent, false);
                for (int k = 0; k < 3; k++) {
                    Render2D.rect(ctx, px + 4f, py + 15f + k * 7f, pw * 0.3f - 12f, 2f, ColorUtil.withAlpha(th.textMuted, 0.6f));
                }
                for (int k = 0; k < 3; k++) {
                    float ry = py + 5f + k * 11.5f, rx = px + pw * 0.3f + 5f, rw = pw * 0.7f - 10f;
                    Render2D.round(ctx, rx, ry, rw, 9f, 2f, ColorUtil.withAlpha(th.raised, 0.9f));
                    Render2D.outline(ctx, rx, ry, rw, 9f, 2f, 0.6f, ColorUtil.withAlpha(th.accent, 0.3f));
                    Render2D.rect(ctx, rx + 4f, ry + 3.5f, rw * 0.35f, 2f, ColorUtil.withAlpha(th.text, 0.8f));
                    boolean on = k != 1;
                    Render2D.round(ctx, rx + rw - 12f, ry + 2.5f, 8f, 4f, 2f, on ? th.accent : ColorUtil.withAlpha(th.text, 0.15f));
                }
                Render2D.outline(ctx, tx, ty, tw, TILE_H, r, sel ? 1.2f : 1f,
                        sel ? th.accent : ColorUtil.withAlpha(live.text, 0.07f + 0.12f * ho));
            });
            FontRenderer.drawV(ctx, th.name, tx + 9f, ty + TILE_H - 17f, sel ? th.accent : ColorUtil.lerp(live.textSecondary, live.text, ho), FontStyle.BODY);
            FontRenderer.drawV(ctx, FontRenderer.trim(th.description, tw - 18f, FontStyle.SMALL), tx + 9f, ty + TILE_H - 8f, live.textMuted, FontStyle.SMALL);
            if (sel) IconRenderer.draw(ctx, Icon.CHECK, tx + tw - 17f, ty + TILE_H - 21f, 8f, th.accent);
        }
        hoverTick.update(over);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !hovered(mx, my)) return false;
        float tw = tileW();
        List<Theme> list = themes();
        for (int i = 0; i < list.size(); i++) {
            float tx = x + (i % cols) * (tw + GAP), ty = y + (i / cols) * (TILE_H + GAP);
            if (mx >= tx && mx < tx + tw && my >= ty && my < ty + TILE_H) {
                WraithClient.get().themes().setTheme(list.get(i), true);
                UiSounds.toggle(true);
                return true;
            }
        }
        return false;
    }
}
