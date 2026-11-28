package dev.wraith.render;

import dev.wraith.font.FontManager;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;
import org.joml.Matrix4f;

/**
 * Wraith Nitro's tag: an elongated hexagon of dark glass with a neon edge, a living flame on the
 * left, "NITRO" in wide italic capitals, and tongues of flame streaming off both points. Everything
 * is in the theme's own colours (gold on Gilded Obsidian), so the tag changes with the theme.
 * <p>
 * {@code since} is seconds since the tag appeared: it ignites over the first ~0.8 s (the edge light
 * races round from the left point, the flame flares up, the side flames burst out), then lives on:
 * the flame flickers, the side flames drift, and a glint runs round the edge every few seconds.
 */
public final class NitroBadge {
    private NitroBadge() {}

    /** Half-width, half-height and the point's depth of the hexagon, in interface units. */
    public static final float HW = 30f, HH = 6.4f, POINT = 5.2f;

    /** The tag's palette for a theme. */
    private record Ink(int edge, int core, int glow, int deep, int fill, int fillTop, int text, int flameIn) {
        static Ink of(Theme t) {
            if (t.gild > 0.5f) {
                return new Ink(Gilding.BRIGHT, Gilding.PALE, Gilding.GOLD, Gilding.BRONZE,
                        0xF0120C05, 0xF0231708, 0xFFFBE9B8, 0xFF2A1A06);
            }
            int edge = ColorUtil.lerp(t.accent, 0xFFFFFFFF, 0.28f);
            return new Ink(edge, ColorUtil.lerp(t.glow, 0xFFFFFFFF, 0.6f), t.glow, t.accentDeep,
                    ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.accentDeep, 0.10f), 0.94f),
                    ColorUtil.withAlpha(ColorUtil.lerp(t.surface, t.accentDeep, 0.22f), 0.94f),
                    ColorUtil.lerp(t.glow, 0xFFFFFFFF, 0.42f),
                    ColorUtil.lerp(t.background, t.accentDeep, 0.35f));
        }
    }

    private static float clamp01(float x) { return x < 0f ? 0f : x > 1f ? 1f : x; }

    private static float smooth(float x) {
        x = clamp01(x);
        return x * x * (3f - 2f * x);
    }

    /** Ease out with a small overshoot. */
    private static float back(float x) {
        x = clamp01(x) - 1f;
        float s = 1.9f;
        return 1f + (s + 1f) * x * x * x + s * x * x;
    }

    /**
     * Draws the tag centred on (cx, cy).
     *
     * @param since seconds since it appeared (drives the ignition)
     * @param time  a running clock in seconds (drives the flame)
     * @param alpha overall opacity
     */
    public static void draw(DrawContext ctx, float cx, float cy, Theme t, float since, float time, float alpha) {
        if (alpha <= 0.004f || since < 0f) return;
        Ink ink = Ink.of(t);
        float grow = back(since / 0.42f);                 // the body pops in
        float trace = smooth((since - 0.05f) / 0.45f);    // the edge light races round
        float burst = clamp01((since - 0.12f) / 0.35f);   // the side flames shoot out
        float flash = (float) Math.exp(-Math.max(0f, since - 0.15f) / 0.18f) * clamp01(since / 0.15f);

        var ms = ctx.getMatrices();
        ms.push();
        ms.translate(cx, cy, 0f);
        float sc = 0.86f + 0.14f * grow;
        ms.scale(sc, sc, 1f);
        Render2D.pushAlpha(alpha * clamp01(since / 0.12f));

        Render2D.batch(ctx, () -> {
            wisps(ctx, ink, time, burst, flash);
            body(ctx, ink, time, trace, flash);
            flame(ctx, ink, -HW + POINT + 6.2f, 0.3f, 1.12f, time, since);
        });
        lettering(ctx, ink, 5.4f, 0f, flash);

        Render2D.popAlpha();
        ms.pop();
    }

    // ------------------------------------------------------------------ body

    private static float[] hexX() { return new float[]{-HW, -HW + POINT, HW - POINT, HW, HW - POINT, -HW + POINT}; }

    private static float[] hexY() { return new float[]{0f, -HH, -HH, 0f, HH, HH}; }

    private static void body(DrawContext ctx, Ink ink, float time, float trace, float flash) {
        float[] xs = hexX(), ys = hexY();
        // a soft halo of the theme's light round the whole tag
        Render2D.glow(ctx, -HW + 1f, -HH, HW * 2f - 2f, HH * 2f, HH, 7f, ColorUtil.withAlpha(ink.glow, 0.16f + 0.25f * flash));
        // dark glass, a little lighter at the top
        int[] cs = {mix(ink.fill, ink.fillTop, 0.5f), ink.fillTop, ink.fillTop, mix(ink.fill, ink.fillTop, 0.5f), ink.fill, ink.fill};
        Render2D.convex(ctx, xs, ys, cs, 6);
        // two faint diagonal streaks of reflected light across the glass
        for (int k = 0; k < 2; k++) {
            float x0 = -HW * 0.42f + k * HW * 0.62f + (float) Math.sin(time * 0.35f + k) * 1.5f, w = 2.2f + k * 1.4f;
            int c = ColorUtil.withAlpha(ink.glow, 0.07f);
            Render2D.quad4(ctx, x0 + 3.2f, -HH + 0.6f, c, x0 + 3.2f + w, -HH + 0.6f, c, x0 + w - 3.2f, HH - 0.6f, ColorUtil.withAlpha(ink.glow, 0f),
                    x0 - 3.2f, HH - 0.6f, ColorUtil.withAlpha(ink.glow, 0f));
        }
        // the neon edge: traced round from the left point as it ignites, both ways at once
        float per = perimeter(xs, ys);
        float drawn = per * 0.5f * trace;
        edgeRun(ctx, xs, ys, 0f, drawn, true, ink, 1f);
        edgeRun(ctx, xs, ys, 0f, drawn, false, ink, 1f);
        // a glint that runs round the edge every few seconds once it's lit
        if (trace >= 1f) {
            float cyc = (time % 4.2f) / 1.1f;
            if (cyc < 1f) {
                float at = smooth(cyc) * per;
                float[] p = pointAt(xs, ys, at);
                Render2D.glowDot(ctx, p[0], p[1], 0.8f, 4.5f, ColorUtil.withAlpha(ink.core, 0.85f * (float) Math.sin(Math.PI * cyc)));
            }
        }
        // the racing heads of the trace
        if (trace > 0f && trace < 1f) {
            for (boolean cw : new boolean[]{true, false}) {
                float[] p = pointAlong(xs, ys, drawn, cw);
                Render2D.glowDot(ctx, p[0], p[1], 0.9f, 5f, ColorUtil.withAlpha(ink.core, 0.95f));
            }
        }
    }

    /** Draws a length of the edge starting at the left point, clockwise or anticlockwise. */
    private static void edgeRun(DrawContext ctx, float[] xs, float[] ys, float from, float len, boolean cw, Ink ink, float a) {
        if (len <= 0.01f) return;
        int n = xs.length;
        float done = 0f;
        for (int i = 0; i < n && done < len; i++) {
            int i0 = cw ? i : (n - i) % n, i1 = cw ? (i + 1) % n : (n - i - 1 + n) % n;
            float x0 = xs[i0], y0 = ys[i0], x1 = xs[i1], y1 = ys[i1];
            float seg = (float) Math.hypot(x1 - x0, y1 - y0);
            float k = Math.min(1f, (len - done) / seg);
            float ex = x0 + (x1 - x0) * k, ey = y0 + (y1 - y0) * k;
            dev.wraith.render.LotusGlow.soft(ctx, x0, y0, ex, ey, 2.6f, ColorUtil.withAlpha(ink.glow, 0.26f * a));
            Render2D.line(ctx, x0, y0, ex, ey, 0.5f, ColorUtil.withAlpha(ink.edge, 0.95f * a), true);
            done += seg;
        }
    }

    private static float perimeter(float[] xs, float[] ys) {
        float p = 0f;
        for (int i = 0; i < xs.length; i++) {
            int j = (i + 1) % xs.length;
            p += (float) Math.hypot(xs[j] - xs[i], ys[j] - ys[i]);
        }
        return p;
    }

    private static float[] pointAt(float[] xs, float[] ys, float d) {
        return pointAlong(xs, ys, d, true);
    }

    private static float[] pointAlong(float[] xs, float[] ys, float d, boolean cw) {
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int i0 = cw ? i : (n - i) % n, i1 = cw ? (i + 1) % n : (n - i - 1 + n) % n;
            float seg = (float) Math.hypot(xs[i1] - xs[i0], ys[i1] - ys[i0]);
            if (d <= seg) {
                float k = d / seg;
                return new float[]{xs[i0] + (xs[i1] - xs[i0]) * k, ys[i0] + (ys[i1] - ys[i0]) * k};
            }
            d -= seg;
        }
        return new float[]{xs[0], ys[0]};
    }

    // ------------------------------------------------------------------ side flames

    /** Three tongues of flame stream off each point, curling and drifting. */
    private static void wisps(DrawContext ctx, Ink ink, float time, float burst, float flash) {
        float out = back(burst);
        if (out <= 0.01f) return;
        float[][] w = { // length, curl (+ down), width, phase, hook (the S at the end)
                {22f, -9f, 6.2f, 0f, 3.5f}, {16f, 7.5f, 5.2f, 1.7f, -3f}, {27f, -2.4f, 4.0f, 3.1f, 2.2f}, {12f, 2.5f, 3.4f, 4.4f, -1.5f}};
        for (int side = -1; side <= 1; side += 2) {
            for (int k = 0; k < w.length; k++) {
                float ph = w[k][3] + (side > 0 ? 0.9f : 0f);
                float breathe = 0.82f + 0.18f * (float) Math.sin(time * (2.1f + k * 0.7f) + ph)
                        + 0.08f * (float) Math.sin(time * 7.3f + ph * 2f);
                float len = w[k][0] * breathe * out, curl = w[k][1] * (1f + 0.25f * (float) Math.sin(time * 1.6f + ph));
                tongue(ctx, side * (HW - 1.6f), 0f, side, len, curl, w[k][4], w[k][2], time, ph, ink, 0.9f + 0.4f * flash);
            }
        }
    }

    private static void tongue(DrawContext ctx, float x0, float y0, int side, float len, float curl, float hook, float width,
                               float time, float ph, Ink ink, float a) {
        int n = 16;
        float px = x0, py = y0;
        for (int i = 1; i <= n; i++) {
            float u = i / (float) n;
            float flick = (float) Math.sin(time * 5.5f + ph + u * 4f) * 0.9f * u;
            float x = x0 + side * len * u, y = y0 + curl * u * u + hook * (float) Math.sin(Math.PI * u) * u * u + flick;
            float taper = (float) Math.pow(1f - u, 1.05f);
            float wd = width * taper + 0.15f;
            int glow = ColorUtil.withAlpha(ink.glow, 0.30f * a * (1f - u * 0.5f));
            int body = ColorUtil.withAlpha(mix(ink.edge, ink.glow, u), 0.62f * a * taper);
            int core = ColorUtil.withAlpha(mix(ink.core, ink.edge, u), 0.75f * a * taper * taper);
            dev.wraith.render.LotusGlow.soft(ctx, px, py, x, y, wd * 3.4f, glow);
            dev.wraith.render.LotusGlow.soft(ctx, px, py, x, y, wd * 1.3f, body);
            dev.wraith.render.LotusGlow.soft(ctx, px, py, x, y, wd * 0.45f, core);
            px = x;
            py = y;
        }
    }

    // ------------------------------------------------------------------ the flame icon

    /** The flame's outline in a unit box (x -0.5..0.5, y 0 at the base, 1 at the tip). */
    private static final float[][] OUTER = {
            {0f, 0f}, {0.30f, 0.04f}, {0.46f, 0.19f}, {0.50f, 0.38f}, {0.44f, 0.58f}, {0.31f, 0.75f}, {0.17f, 0.88f},
            {0.06f, 1.0f}, {-0.04f, 0.84f}, {-0.10f, 0.69f}, {-0.30f, 0.80f}, {-0.43f, 0.57f}, {-0.49f, 0.36f},
            {-0.43f, 0.16f}, {-0.28f, 0.04f}};
    private static final float[][] INNER = {
            {0f, 0.05f}, {0.15f, 0.12f}, {0.21f, 0.27f}, {0.15f, 0.42f}, {0.05f, 0.55f}, {-0.05f, 0.43f},
            {-0.15f, 0.28f}, {-0.12f, 0.12f}};

    /** A living flame, base at (x, y + size/2): its tip and licks waver, it breathes, it flares as the tag ignites. */
    /**
     * The Nitro mark: the badge's flame on its own, {@code height} tall and centred on (cx, cy), in
     * the theme's colours. Used next to modules and settings that Wraith Nitro added or rebuilt.
     */
    public static void mark(DrawContext ctx, float cx, float cy, float height, Theme t, float alpha) {
        if (alpha <= 0.01f) return;
        if (!dev.wraith.WraithClient.get().settings().nitroMarks.get()) return;
        float time = (System.currentTimeMillis() % 100_000L) / 1000f + cx * 0.013f; // each flame flickers on its own
        Ink ink = Ink.of(t);
        Render2D.pushAlpha(alpha);
        if (Render2D.inBatch()) flame(ctx, ink, cx, cy, height / 9.6f, time, 10f);
        else Render2D.batch(ctx, () -> flame(ctx, ink, cx, cy, height / 9.6f, time, 10f));
        Render2D.popAlpha();
    }

    private static void flame(DrawContext ctx, Ink ink, float x, float y, float k, float time, float since) {
        float ignite = back((since - 0.08f) / 0.4f);
        if (ignite <= 0.01f) return;
        float size = 9.6f * ignite * k;
        float baseY = y + size * 0.48f;
        float lift = 1f + 0.06f * (float) Math.sin(time * 9.1f) + 0.04f * (float) Math.sin(time * 14.7f + 1f);
        float[] ox = new float[OUTER.length], oy = new float[OUTER.length];
        for (int i = 0; i < OUTER.length; i++) {
            float fx = OUTER[i][0], fy = OUTER[i][1];
            float sway = ((float) Math.sin(time * 6.2f + fy * 3.1f) * 0.06f + (float) Math.sin(time * 11.3f + fy * 5f) * 0.025f) * fy;
            ox[i] = x + (fx + sway) * size * 0.78f;
            oy[i] = baseY - fy * size * (fy > 0.6f ? lift : 1f);
        }
        float bx = x, by = baseY - size * 0.30f;
        // its own glow first
        Render2D.glowDot(ctx, x, baseY - size * 0.45f, size * 0.2f, size * 1.15f,
                ColorUtil.withAlpha(ink.glow, 0.30f + 0.08f * (float) Math.sin(time * 8f)));
        // the fill: a fan from inside, bright at the heart, the theme's glow at the edges
        int heart = ink.core, rim = ColorUtil.lerp(ink.glow, ink.core, 0.25f);
        for (int i = 0; i < OUTER.length; i++) {
            int j = (i + 1) % OUTER.length;
            Render2D.triangle(ctx, bx, by, heart, ox[i], oy[i], rim, ox[j], oy[j], rim);
        }
        // the dark heart of the flame, bobbing
        float bob = (float) Math.sin(time * 7.4f) * 0.04f;
        float[] ix = new float[INNER.length], iy = new float[INNER.length];
        for (int i = 0; i < INNER.length; i++) {
            ix[i] = x + (INNER[i][0] + bob * INNER[i][1]) * size * 0.78f;
            iy[i] = baseY - INNER[i][1] * size * (1f + bob);
        }
        float hx = x, hy = baseY - size * 0.24f;
        for (int i = 0; i < INNER.length; i++) {
            int j = (i + 1) % INNER.length;
            Render2D.triangle(ctx, hx, hy, ink.flameIn, ix[i], iy[i], ink.flameIn, ix[j], iy[j], ink.flameIn);
        }
        // a few sparks lifting off the tip
        for (int s = 0; s < 3; s++) {
            float cyc = (time * (0.9f + s * 0.27f) + s * 0.37f) % 1f;
            float sx = x + (float) Math.sin(s * 2.1f + time * 3f) * size * 0.18f, sy = baseY - size * (1.0f + cyc * 0.55f);
            Render2D.glowDot(ctx, sx, sy, 0.35f, 1.6f, ColorUtil.withAlpha(ink.core, 0.6f * (1f - cyc)));
        }
    }

    // ------------------------------------------------------------------ lettering

    private static void lettering(DrawContext ctx, Ink ink, float x, float y, float flash) {
        var ms = ctx.getMatrices();
        String word = "NITRO";
        float scale = 0.86f, spacing = 0.9f;
        float phys = Render2D.physicalScale();
        ms.push();
        ms.translate(x, y, 0f);
        ms.scale(scale, scale, 1f);
        ms.peek().getPositionMatrix().mul(new Matrix4f().m10(-0.21f)); // italic lean
        Render2D.setPhysicalScale(phys * scale);
        FontManager.setPhysicalScale(phys * scale);
        float tw = FontRenderer.widthSpaced(word, spacing, FontStyle.DISPLAY);
        GlowRenderer.glow(ctx, -tw / 2f, -3f, tw, 6f, 3f, 10f, ColorUtil.withAlpha(ink.glow, 0.22f + 0.4f * flash));
        FontRenderer.drawSpaced(ctx, word, -tw / 2f + 0.45f, 0.4f, spacing, ColorUtil.withAlpha(ink.deep, 0.75f), FontStyle.DISPLAY); // depth
        for (float o = 0f; o <= 0.61f; o += 0.2f) // weight: the wide face drawn heavy, like the badge's lettering
            FontRenderer.drawSpaced(ctx, word, -tw / 2f + o, 0f, spacing, ink.text, FontStyle.DISPLAY);
        Render2D.setPhysicalScale(phys);
        FontManager.setPhysicalScale(phys);
        ms.pop();
    }

    private static int mix(int a, int b, float t) { return ColorUtil.lerp(a, b, t); }
}
