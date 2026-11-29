package dev.wraith.render;

import dev.wraith.render.vector.Geom;
import dev.wraith.util.ColorUtil;

/**
 * A quick sweep of light across a rounded panel: three solid bars, a thick one in the middle with a
 * thinner one either side, travelling from the bottom-right corner to the top left. Their widths
 * ease as they go: slim as they leave the corner, broadest crossing the middle, slim again as they
 * leave. Flat, faint and crisp-edged (a hair of anti-aliasing, no glow), clipped exactly to the
 * rounded panel.
 */
public final class Sheen {
    private static final int CORNER_SEG = 7;
    private static final float[] PX = new float[4 * (CORNER_SEG + 1)], PY = new float[4 * (CORNER_SEG + 1)];
    private static final float[] AX = new float[96], AY = new float[96], BX = new float[96], BY = new float[96];
    private static final int[] CS = new int[96];
    private static final float INV_SQRT2 = 0.70710677f;
    /** Edge softness of each bar, in GUI units (just enough to anti-alias). */
    private static final float FEATHER = 0.9f;
    // bar widths and gaps (GUI units) at the ends and in the middle of the sweep
    private static final float MID_MIN = 4f, MID_MAX = 15f, SIDE_MIN = 1.2f, SIDE_MAX = 3.6f, GAP_MIN = 3f, GAP_MAX = 6f;
    /** How bright the side bars are next to the middle one. */
    private static final float SIDE_ALPHA = 0.7f;
    private static final float EXTENT = MID_MAX / 2f + GAP_MAX + SIDE_MAX + FEATHER;

    // the profile across the band this frame: stop positions (+ = ahead) and opacity
    private static final float[] STOP_D = new float[18], STOP_A = new float[18];
    private static int stops;

    private Sheen() {}

    /** Where the geometry goes (the game's renderer, or an offline preview). */
    public interface Sink {
        /** A convex polygon with a colour per point. */
        void convex(float[] xs, float[] ys, int[] cs, int n);

        /** A quad with a colour per corner, in order around it. */
        void quad(float x0, float y0, int c0, float x1, float y1, int c1, float x2, float y2, int c2, float x3, float y3, int c3);
    }

    /**
     * @param progress 0..1 of the sweep (eased by the caller); the bars start beyond the
     *                 bottom-right corner and end beyond the top-left one
     * @param color    the light's colour; its alpha is the opacity of the middle bar
     */
    public static void draw(Sink out, float x, float y, float w, float h, float r, float progress, int color) {
        if (progress <= 0f || progress >= 1f) return;
        int n = roundRect(PX, PY, x, y, w, h, r);
        float span = (w + h) * INV_SQRT2;
        float c = -EXTENT + (span + EXTENT * 2f) * progress;
        float bx = x + w, by = y + h;
        float peak = ColorUtil.alpha(color) / 255f;
        int rgb = color & 0x00FFFFFF;
        float ends = Math.min(1f, Math.min(progress, 1f - progress) / 0.1f);
        float env = ends * ends * (3f - 2f * ends);
        // widths swell towards the middle of the panel and slim off towards the corners
        float pos = Math.max(0f, Math.min(1f, c / Math.max(1f, span)));
        float swell = (float) Math.sin(Math.PI * pos);
        swell = swell * swell * (3f - 2f * swell);
        float mid = MID_MIN + (MID_MAX - MID_MIN) * swell;
        float side = SIDE_MIN + (SIDE_MAX - SIDE_MIN) * swell;
        float gap = GAP_MIN + (GAP_MAX - GAP_MIN) * swell;
        stops = 0;
        bar(-mid / 2f - gap - side, -mid / 2f - gap, SIDE_ALPHA);
        bar(-mid / 2f, mid / 2f, 1f);
        bar(mid / 2f + gap, mid / 2f + gap + side, SIDE_ALPHA);

        for (int i = 0; i + 1 < stops; i++) {
            if (STOP_A[i] <= 0f && STOP_A[i + 1] <= 0f) continue; // the gaps between bars
            float s0 = c + STOP_D[i], s1 = c + STOP_D[i + 1];
            if (s1 <= 0f || s0 >= span || s1 - s0 < 1e-4f) continue;
            // the strip s0 <= s <= s1, as two half-planes, cut out of the panel
            int m = strip(n, bx, by, s0, s1);
            if (m < 3) continue;
            for (int j = 0; j < m; j++) {
                float s = ((bx - AX[j]) + (by - AY[j])) * INV_SQRT2;
                float t = Math.max(0f, Math.min(1f, (s - s0) / (s1 - s0)));
                float a = (STOP_A[i] + (STOP_A[i + 1] - STOP_A[i]) * t) * peak * env;
                CS[j] = ColorUtil.withAlpha(rgb, a);
            }
            out.convex(AX, AY, CS, m);
        }
    }

    /** One solid bar from {@code a} to {@code b} across the band, with an anti-aliased edge either side. */
    private static void bar(float a, float b, float alpha) {
        float f = Math.min(FEATHER, (b - a) / 2f);
        push(a - f, 0f);
        push(a, alpha);
        push(b, alpha);
        push(b + f, 0f);
    }

    private static void push(float d, float a) {
        STOP_D[stops] = d;
        STOP_A[stops++] = a;
    }

    /** Clips the panel outline (PX/PY) to s0 <= s <= s1; result in AX/AY. */
    private static int strip(int n, float bx, float by, float s0, float s1) {
        // s = ((bx - x) + (by - y)) / sqrt2; the line s = v passes through (bx - v*sqrt2, by)
        // and runs along (1, -1). Keep s >= s0: the side further from the corner.
        float k0 = s0 / INV_SQRT2, k1 = s1 / INV_SQRT2;
        int m = Geom.clip(PX, PY, n, bx - k0, by, bx - k0 + 1f, by - 1f, false, BX, BY);
        if (m < 3) return 0;
        return Geom.clip(BX, BY, m, bx - k1, by, bx - k1 + 1f, by - 1f, true, AX, AY);
    }

    /** A rounded rectangle's outline (clockwise on screen, always the same point count). */
    private static int roundRect(float[] ox, float[] oy, float x, float y, float w, float h, float r) {
        r = Math.max(0f, Math.min(r, Math.min(w, h) / 2f));
        float[][] corners = {{x + r, y + r, 180f}, {x + w - r, y + r, 270f}, {x + w - r, y + h - r, 0f}, {x + r, y + h - r, 90f}};
        int o = 0;
        for (float[] c : corners) {
            for (int s = 0; s <= CORNER_SEG; s++) {
                double a = Math.toRadians(c[2] + 90.0 * s / CORNER_SEG);
                ox[o] = c[0] + (float) Math.cos(a) * r;
                oy[o++] = c[1] + (float) Math.sin(a) * r;
            }
        }
        return o;
    }

    /** The sweep's easing: a quick start, a fast glide across, a soft finish. */
    public static float ease(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return t < 0.5f ? 2f * t * t : 1f - (float) Math.pow(-2f * t + 2f, 2) / 2f;
    }
}
