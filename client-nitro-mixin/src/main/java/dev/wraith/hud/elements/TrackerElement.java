package dev.wraith.hud.elements;

import dev.wraith.WraithClient;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.hud.HudElement;
import dev.wraith.module.impl.render.BlockTracker;
import dev.wraith.render.Icon;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Block Tracker's readout: an arrow that turns towards the tracked block as you look around,
 * then its name, distance, compass direction and how far above or below you it is. Shown while
 * Block Tracker is on and has found one.
 */
public final class TrackerElement extends HudElement {
    private static final float H = 14f, PAD = 5f, ARROW = 10f;
    private static final String PREVIEW = "Spawner  42 m  NE  12 below";

    public TrackerElement() {
        super("block_tracker", "Block Tracker", "Arrow, distance and direction to the block Block Tracker is tracking",
                Icon.TARGET, true, AnchorX.CENTER, AnchorY.CENTER, 0f, 24f);
    }

    private static BlockTracker module() {
        WraithClient w = WraithClient.get();
        return w == null || w.modules() == null ? null : w.modules().get(BlockTracker.class);
    }

    /** Shown only while Block Tracker is on and tracking something (or in the HUD editor). */
    @Override
    public boolean isVisible() {
        BlockTracker m = module();
        return super.isVisible() && m != null && m.isEnabled() && BlockTracker.hasTarget();
    }

    private static String text(boolean editor) {
        String s = BlockTracker.readout();
        return s == null ? (editor ? PREVIEW : "") : s;
    }

    @Override
    public void measure(boolean editor) {
        width = PAD + ARROW + 5f + FontRenderer.width(text(editor), FontStyle.MONO) + PAD;
        height = H;
    }

    @Override
    public void render(DrawContext ctx, Theme t, float dt, boolean editor) {
        String s = text(editor);
        if (s.isEmpty()) return;
        BlockTracker m = module();
        int accent = m == null ? t.accent : m.arrowColor();
        float r = Ui.r(4.5f);
        float angle = BlockTracker.hasTarget() ? BlockTracker.arrowAngle() : 45f;
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, 0, 0, width, height, r, 6f, ColorUtil.withAlpha(0xFF000000, 0.22f));
            Render2D.roundGradient(ctx, 0, 0, width, height, r, ColorUtil.withAlpha(t.raised, 0.78f), ColorUtil.withAlpha(t.background, 0.82f), true);
            Render2D.outline(ctx, 0, 0, width, height, r, 1f, ColorUtil.withAlpha(t.text, 0.09f), ColorUtil.withAlpha(t.text, 0.03f), true);
            // the arrow: points up when it's straight ahead, turns as you look around
            float cx = PAD + ARROW / 2f, cy = H / 2f, len = ARROW / 2f;
            double a = Math.toRadians(angle);
            float sin = (float) Math.sin(a), cos = (float) Math.cos(a);
            float[][] pts = {{0f, -len}, {-len * 0.75f, len * 0.8f}, {len * 0.75f, len * 0.8f}};
            float[] xs = new float[3], ys = new float[3];
            for (int i = 0; i < 3; i++) {
                xs[i] = cx + pts[i][0] * cos - pts[i][1] * sin;
                ys[i] = cy + pts[i][0] * sin + pts[i][1] * cos;
            }
            Render2D.triangle(ctx, xs[0], ys[0], xs[1], ys[1], xs[2], ys[2], accent);
        });
        FontRenderer.drawV(ctx, s, PAD + ARROW + 5f, H / 2f, t.text, FontStyle.MONO);
    }
}
