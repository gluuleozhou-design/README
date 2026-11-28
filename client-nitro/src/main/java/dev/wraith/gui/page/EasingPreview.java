package dev.wraith.gui.page;

import dev.wraith.animation.Animations;
import dev.wraith.animation.Ease;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/** Live curves for each easing, looping at the current animation speed. */
final class EasingPreview extends Block {
    private static final Ease[] EASES = {Ease.LINEAR, Ease.IN, Ease.OUT, Ease.IN_OUT, Ease.OUT_EXPO, Ease.OUT_BACK, Ease.OUT_ELASTIC};
    private static final String[] NAMES = {"Linear", "Ease in", "Ease out", "In and out", "Expo", "Back", "Elastic"};
    private static final float TILE_H = 58f;
    private int cols = 4;

    @Override
    float measure(float width, float dt) {
        cols = Math.max(2, (int) ((width + 6f) / 96f));
        int rows = (EASES.length + cols - 1) / cols;
        return rows * TILE_H + (rows - 1) * 6f;
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float tw = (w - (cols - 1) * 6f) / cols;
        float cycle = 1.6f;
        float time = (System.currentTimeMillis() % 100000L) / 1000f * Animations.speed();
        float p = (time % cycle) / 1.1f;
        float prog = Math.min(1f, p);
        float r = Ui.r(Ui.R_CARD);
        for (int i = 0; i < EASES.length; i++) {
            float tx = x + (i % cols) * (tw + 6f), ty = y + (i / cols) * (TILE_H + 6f);
            Ease e = EASES[i];
            float gx = tx + 10f, gy = ty + 20f, gw = tw - 20f, gh = 28f;
            Render2D.batch(ctx, () -> {
                Render2D.round(ctx, tx, ty, tw, TILE_H, r, ColorUtil.withAlpha(t.background, 0.55f));
                Render2D.outline(ctx, tx, ty, tw, TILE_H, r, 1f, ColorUtil.withAlpha(t.accent, 0.12f));
                float px = gx, py = gy + gh;
                for (int s = 1; s <= 24; s++) {
                    float u = s / 24f;
                    float nx = gx + gw * u, ny = gy + gh - gh * e.apply(u);
                    Render2D.line(ctx, px, py, nx, ny, 1f, ColorUtil.withAlpha(t.accent, 0.45f), false);
                    px = nx;
                    py = ny;
                }
                float v = e.apply(prog);
                GlowRenderer.dot(ctx, gx + gw * prog, gy + gh - gh * v, 2f, 4f, t.glow);
            });
            FontRenderer.drawV(ctx, NAMES[i], tx + 10f, ty + 10f, t.textSecondary, FontStyle.SMALL);
        }
    }
}
