package dev.wraith.render;

import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Gilded Obsidian's finish, drawn over a window: obsidian texture (grain, glassy fracture arcs and
 * a cold sheen) under the content, and over it a polished gold lining with light running round it,
 * a hairline inside it and art-deco corners. Everything scales with {@code amount} (the theme's
 * {@link Theme#gild}, blended), so switching themes fades it in and out.
 */
public final class Gilding {
    /** Polished gold, from the deepest shadow to the brightest highlight. */
    public static final int SHADOW = 0xFF6B4512, BRONZE = 0xFF9A6C22, GOLD = 0xFFD9AA48, BRIGHT = 0xFFF4D27A, PALE = 0xFFFFF6D6;

    private static final int GRAIN = 420;
    private static final float[] GX = new float[GRAIN], GY = new float[GRAIN], GA = new float[GRAIN];
    static {
        long s = 0x6F1D5EEDL;
        for (int i = 0; i < GRAIN; i++) {
            s = s * 6364136223846793005L + 1442695040888963407L;
            GX[i] = ((s >>> 33) & 0xFFFF) / 65535f;
            s = s * 6364136223846793005L + 1442695040888963407L;
            GY[i] = ((s >>> 33) & 0xFFFF) / 65535f;
            s = s * 6364136223846793005L + 1442695040888963407L;
            GA[i] = ((s >>> 33) & 0xFFFF) / 65535f;
        }
    }

    private Gilding() {}

    /** A gold tone along the metal's bands (k 0..1 → shadow, gold, highlight, gold, shadow...). */
    public static int metal(float k) {
        k = k - (float) Math.floor(k);
        float[] at = {0f, 0.14f, 0.26f, 0.36f, 0.52f, 0.66f, 0.76f, 0.88f, 1f};
        int[] c = {SHADOW, GOLD, PALE, BRIGHT, BRONZE, GOLD, PALE, GOLD, SHADOW};
        for (int i = 1; i < at.length; i++) {
            if (k <= at[i]) return ColorUtil.lerp(c[i - 1], c[i], (k - at[i - 1]) / (at[i] - at[i - 1]));
        }
        return SHADOW;
    }

    /**
     * Obsidian inside a window (call inside a batch, after the fill), as the launcher does it: warm
     * light pooling in from the top-left, the faintest grain, a few glassy fracture arcs and a cold
     * slanted sheen. Quiet on purpose: the gold is the lining's job.
     */
    public static void texture(DrawContext ctx, float x, float y, float w, float h, float r, float amount) {
        if (amount <= 0.01f) return;
        // warm light from the top-left corner (two soft washes, rounded with the window)
        int warm = ColorUtil.withAlpha(0xFFFFC86E, 0.07f * amount), none = ColorUtil.withAlpha(0xFFFFC86E, 0f);
        Render2D.roundGradient(ctx, x, y, w, h * 0.55f, r, warm, none, true);
        Render2D.roundGradient(ctx, x, y, w * 0.45f, h, r, ColorUtil.withAlpha(0xFFFFC86E, 0.045f * amount), none, false);
        // and a little from the bottom-right
        Render2D.roundGradient(ctx, x + w * 0.6f, y + h * 0.55f, w * 0.4f, h * 0.45f, r, none, ColorUtil.withAlpha(0xFFFFBE5A, 0.03f * amount), true);
        // grain: tiny warm and cold specks, barely there
        float px = Render2D.px();
        for (int i = 0; i < GRAIN; i += 2) {
            float gx = x + r * 0.4f + GX[i] * (w - r * 0.8f), gy = y + r * 0.4f + GY[i] * (h - r * 0.8f);
            int c = i % 3 == 0 ? 0xFFB9C4FF : 0xFFFFE6B0;
            Render2D.rect(ctx, gx, gy, px * (1f + GA[i]), px * (1f + GA[i]), ColorUtil.withAlpha(c, (0.012f + 0.022f * GA[i]) * amount));
        }
        // glassy fracture arcs (conchoidal ripples), faint
        int line = ColorUtil.withAlpha(0xFFFFEBC2, 0.04f * amount), cold = ColorUtil.withAlpha(0xFFC8D2FF, 0.03f * amount);
        Render2D.arc(ctx, x + w * 0.74f, y - h * 0.18f, w * 0.42f, 0.6f, 90f, 160f, line);
        Render2D.arc(ctx, x + w * 0.74f, y - h * 0.18f, w * 0.47f, 0.4f, 96f, 150f, line);
        Render2D.arc(ctx, x + w * 0.12f, y + h * 1.1f, w * 0.38f, 0.5f, 280f, 345f, line);
        Render2D.arc(ctx, x + w * 0.95f, y + h * 0.8f, w * 0.22f, 0.5f, 185f, 250f, cold);
        // a slanted sheen across the glass
        float s0 = x + w * 0.34f, bw = w * 0.16f, slant = h * 0.35f;
        int clear = ColorUtil.withAlpha(0xFFC8D0FF, 0f), sheen = ColorUtil.withAlpha(0xFFC8D0FF, 0.03f * amount);
        Render2D.quad4(ctx, s0, y + 1, clear, s0 + bw / 2, y + 1, sheen, s0 + bw / 2 - slant, y + h - 1, sheen, s0 - slant, y + h - 1, clear);
        Render2D.quad4(ctx, s0 + bw / 2, y + 1, sheen, s0 + bw, y + 1, clear, s0 + bw - slant, y + h - 1, clear, s0 + bw / 2 - slant, y + h - 1, sheen);
    }

    /** A card's gold frame (the launcher's cards): bright at the top, falling to bronze, a touch brighter when lit. */
    public static void cardEdge(DrawContext ctx, float x, float y, float w, float h, float r, float lit, float amount) {
        if (amount <= 0.01f) return;
        Render2D.outline(ctx, x, y, w, h, r, 0.8f, ColorUtil.withAlpha(BRIGHT, (0.5f + 0.3f * lit) * amount),
                ColorUtil.withAlpha(BRONZE, (0.2f + 0.2f * lit) * amount), true);
        // a hairline of light along the top inside edge
        Render2D.rect(ctx, x + r, y + 1f, w - 2f * r, Render2D.px(), ColorUtil.withAlpha(0xFFFFECB4, (0.08f + 0.06f * lit) * amount));
    }

    /** A thin gold rule with a small diamond in the middle (under the wordmark, as in the launcher). */
    public static void rule(DrawContext ctx, float cx, float y, float halfW, float amount) {
        if (amount <= 0.01f) return;
        int clear = ColorUtil.withAlpha(GOLD, 0f), mid = ColorUtil.withAlpha(PALE, 0.75f * amount), side = ColorUtil.withAlpha(BRONZE, 0.55f * amount);
        float t = 0.6f;
        Render2D.gradientRect(ctx, cx - halfW, y - t / 2f, halfW * 0.45f, t, clear, side, side, clear);
        Render2D.gradientRect(ctx, cx - halfW * 0.55f, y - t / 2f, halfW * 0.55f, t, side, mid, mid, side);
        Render2D.gradientRect(ctx, cx, y - t / 2f, halfW * 0.55f, t, mid, side, side, mid);
        Render2D.gradientRect(ctx, cx + halfW * 0.55f, y - t / 2f, halfW * 0.45f, t, side, clear, clear, side);
        Render2D.star(ctx, cx, y, 2.4f, 0.8f, 4, 0f, ColorUtil.withAlpha(PALE, amount));
        Render2D.glowDot(ctx, cx, y, 0.5f, 3.2f, ColorUtil.withAlpha(BRIGHT, 0.5f * amount));
    }

    /** A point on a rounded rectangle's edge, p 0..1 clockwise from the top-left corner's end. */
    private static void edge(float x, float y, float w, float h, float r, float p, float[] out) {
        float sw = w - 2 * r, sh = h - 2 * r, arc = (float) (Math.PI * r / 2);
        float total = 2 * sw + 2 * sh + 4 * arc, d = (p - (float) Math.floor(p)) * total;
        float[] seg = {sw, arc, sh, arc, sw, arc, sh, arc};
        int i = 0;
        while (i < 7 && d > seg[i]) d -= seg[i++];
        switch (i) {
            case 0 -> { out[0] = x + r + d; out[1] = y; }
            case 1 -> { double a = d / r; out[0] = x + w - r + (float) Math.sin(a) * r; out[1] = y + r - (float) Math.cos(a) * r; }
            case 2 -> { out[0] = x + w; out[1] = y + r + d; }
            case 3 -> { double a = d / r; out[0] = x + w - r + (float) Math.cos(a) * r; out[1] = y + h - r + (float) Math.sin(a) * r; }
            case 4 -> { out[0] = x + w - r - d; out[1] = y + h; }
            case 5 -> { double a = d / r; out[0] = x + r - (float) Math.sin(a) * r; out[1] = y + h - r + (float) Math.cos(a) * r; }
            case 6 -> { out[0] = x; out[1] = y + h - r - d; }
            default -> { double a = d / r; out[0] = x + r - (float) Math.cos(a) * r; out[1] = y + r - (float) Math.sin(a) * r; }
        }
    }

    /**
     * The window's gold, as the launcher wears it (call inside a batch, over the content): a fine
     * polished outline, a hairline a few units inside it, art-deco corner pieces (two nested rounded
     * Ls, a gem and two beads) and a soft glint that runs round the edge every nine seconds.
     */
    public static void lining(DrawContext ctx, float x, float y, float w, float h, float r, float time, float amount) {
        if (amount <= 0.01f) return;
        Render2D.pushAlpha(amount);
        // the outline: polished, bright along the top falling to bronze
        Render2D.outline(ctx, x, y, w, h, r, 1.1f, ColorUtil.withAlpha(BRIGHT, 0.95f), ColorUtil.withAlpha(BRONZE, 0.85f), true);
        // inner hairline
        float in = 3.2f;
        Render2D.outline(ctx, x + in, y + in, w - 2 * in, h - 2 * in, Math.max(1f, r - in * 0.7f), 0.45f,
                ColorUtil.withAlpha(BRIGHT, 0.42f), ColorUtil.withAlpha(BRONZE, 0.16f), true);
        // corners: the launcher's piece, 64 units square drawn 21 wide
        float k = 21f / 64f;
        float[][] at = {{x + 1.2f, y + 1.2f, 1, 1}, {x + w - 1.2f, y + 1.2f, -1, 1}, {x + 1.2f, y + h - 1.2f, 1, -1}, {x + w - 1.2f, y + h - 1.2f, -1, -1}};
        int g = ColorUtil.withAlpha(0xFFE8C46C, 0.9f);
        for (float[] c : at) {
            float ox = c[0], oy = c[1], sx = c[2] * k, sy = c[3] * k;
            corner(ctx, ox, oy, sx, sy, 2f, 40f, 14f, 26f, 0.5f, g);   // M2 40V14Q2 2 14 2h26
            corner(ctx, ox, oy, sx, sy, 10f, 34f, 18f, 16f, 0.4f, ColorUtil.withAlpha(g, 0.7f)); // M10 34V18q0-8 8-8h16
            // the gem: a diamond at (18, 25) in the piece
            float gx = ox + sx * 18f, gy = oy + sy * 25f;
            Render2D.star(ctx, gx, gy, 7f * k, 7f * k * 0.707f, 4, 0f, ColorUtil.withAlpha(0xFFF3D27C, 0.95f));
            Render2D.glowDot(ctx, gx, gy, 0.35f, 2.4f, ColorUtil.withAlpha(BRIGHT, 0.35f));
            Render2D.circle(ctx, ox + sx * 40f, oy + sy * 2f, 0.55f, ColorUtil.withAlpha(PALE, 0.95f));
            Render2D.circle(ctx, ox + sx * 2f, oy + sy * 40f, 0.55f, ColorUtil.withAlpha(PALE, 0.95f));
        }
        // a glint running round the lining (every nine seconds): a short tapered streak with a hot head
        float[] p = new float[2], q = new float[2];
        float head = time / 9f;
        edge(x, y, w, h, r, head, q);
        Render2D.glowDot(ctx, q[0], q[1], 0.7f, 3.4f, ColorUtil.withAlpha(PALE, 0.8f));
        for (int i = 1; i <= 16; i++) {
            float f = i / 16f;
            edge(x, y, w, h, r, head - f * 0.04f, p);
            float a = (1f - f) * (1f - f);
            Render2D.line(ctx, q[0], q[1], p[0], p[1], 1.3f * (1f - f * 0.7f), ColorUtil.withAlpha(f < 0.2f ? PALE : BRIGHT, 0.75f * a), false);
            q[0] = p[0];
            q[1] = p[1];
        }
        Render2D.popAlpha();
    }

    /**
     * One rounded L of the corner piece: from (a, end) up to (a, a + rad), a quarter turn, then
     * along to (end2, a). Piece units, mirrored by the signs of {@code sx} / {@code sy}.
     */
    private static void corner(DrawContext ctx, float ox, float oy, float sx, float sy, float a, float end, float turnTo, float run,
                               float width, int color) {
        float rad = turnTo - a;
        Render2D.line(ctx, ox + sx * a, oy + sy * end, ox + sx * a, oy + sy * (a + rad), width, color, true);
        float px0 = ox + sx * a, py0 = oy + sy * (a + rad);
        for (int i = 1; i <= 6; i++) {
            double t = i / 6.0 * Math.PI / 2;
            float cx = a + rad - rad * (float) Math.cos(t), cy = a + rad - rad * (float) Math.sin(t);
            float px1 = ox + sx * cx, py1 = oy + sy * cy;
            Render2D.line(ctx, px0, py0, px1, py1, width, color, true);
            px0 = px1;
            py0 = py1;
        }
        Render2D.line(ctx, px0, py0, ox + sx * (turnTo + run), oy + sy * a, width, color, true);
    }
}
