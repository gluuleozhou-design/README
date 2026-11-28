package dev.wraith.render;

import dev.wraith.render.vector.Part;
import dev.wraith.render.vector.Shape;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import org.joml.Matrix4f;

/**
 * Wraith's vector renderer. Everything is emitted as coloured geometry into the vanilla GUI
 * render layer, so no custom shaders or GL state are involved: that keeps it compatible with
 * other mods and with Minecraft's own batching.
 * <p>
 * Edges are anti-aliased with a one-physical-pixel feather ring. Several shapes can share one
 * draw call by wrapping them in {@link #batch}. Text must never be drawn inside a batch.
 */
public final class Render2D {
    private static final int MAX_SEG = 18;
    private static final int MAX_PTS = 4 * (MAX_SEG + 1);
    private static final float[] AX = new float[MAX_PTS], AY = new float[MAX_PTS];
    private static final float[] BX = new float[MAX_PTS], BY = new float[MAX_PTS];
    private static final int[] AC = new int[MAX_PTS];

    private static final float[] ALPHA_STACK = new float[64];
    private static int alphaDepth;
    private static float alpha = 1f;
    private static float phys = 2f;

    private static DrawContext batchCtx;
    private static VertexConsumer buf;
    private static Matrix4f mat;

    // Gradient state for the current fill.
    private static int gA, gB;
    private static boolean gVertical;
    private static float gStart, gLen;

    private Render2D() {}

    // ------------------------------------------------------------------ state

    /** Starts a render root: resets the alpha stack and sets the pixel density. */
    public static void begin(float physicalScale) {
        phys = Math.max(0.5f, physicalScale);
        alphaDepth = 0;
        alpha = 1f;
    }

    public static void setPhysicalScale(float physicalScale) { phys = Math.max(0.5f, physicalScale); }

    public static float physicalScale() { return phys; }

    /** The size of one physical pixel in the current units. */
    public static float px() { return 1f / phys; }

    /** Snaps a coordinate to the physical pixel grid (assumes no translation inside a unit). */
    public static float snap(float v) { return Math.round(v * phys) / phys; }

    public static void pushAlpha(float a) {
        if (alphaDepth < ALPHA_STACK.length) ALPHA_STACK[alphaDepth++] = alpha;
        alpha *= Math.max(0f, Math.min(1f, a));
    }

    public static void popAlpha() {
        if (alphaDepth > 0) alpha = ALPHA_STACK[--alphaDepth];
        else alpha = 1f;
    }

    public static float alpha() { return alpha; }

    /** Applies the current alpha stack to a colour. */
    public static int apply(int color) { return alpha >= 1f ? color : ColorUtil.mulAlpha(color, alpha); }

    public static boolean inBatch() { return buf != null; }

    /** Runs {@code drawing} with every shape going into one draw call. */
    public static void batch(DrawContext ctx, Runnable drawing) {
        if (buf != null) {
            drawing.run();
            return;
        }
        ctx.draw(vcp -> {
            buf = vcp.getBuffer(RenderLayer.getGui());
            batchCtx = ctx;
            try {
                drawing.run();
            } finally {
                buf = null;
                batchCtx = null;
            }
        });
    }

    private static void refreshMatrix() { mat = batchCtx.getMatrices().peek().getPositionMatrix(); }

    // ------------------------------------------------------------------ emitters

    private static void v(float x, float y, int c) { buf.vertex(mat, x, y, 0f).color(c); }

    /** Emits a quad with its winding normalised to match vanilla GUI quads. */
    private static void quad(float x0, float y0, int c0, float x1, float y1, int c1,
                             float x2, float y2, int c2, float x3, float y3, int c3) {
        float area = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0) + (x2 - x0) * (y3 - y0) - (y2 - y0) * (x3 - x0);
        if (area > 0f) {
            v(x0, y0, c0); v(x3, y3, c3); v(x2, y2, c2); v(x1, y1, c1);
        } else {
            v(x0, y0, c0); v(x1, y1, c1); v(x2, y2, c2); v(x3, y3, c3);
        }
    }

    private static void tri(float x0, float y0, int c0, float x1, float y1, int c1, float x2, float y2, int c2) {
        quad(x0, y0, c0, x1, y1, c1, x2, y2, c2, x2, y2, c2);
    }

    // ------------------------------------------------------------------ rectangles

    /** Plain rectangle without anti-aliasing: for hairlines and pixel-aligned fills. */
    public static void rect(DrawContext ctx, float x, float y, float w, float h, int color) {
        if (w <= 0f || h <= 0f) return;
        if (buf == null) { batch(ctx, () -> rect(ctx, x, y, w, h, color)); return; }
        refreshMatrix();
        int c = apply(color);
        if (ColorUtil.alpha(c) == 0) return;
        quad(x, y, c, x, y + h, c, x + w, y + h, c, x + w, y, c);
    }

    /** Rectangle with independent corner colours (top-left, top-right, bottom-right, bottom-left). */
    public static void gradientRect(DrawContext ctx, float x, float y, float w, float h, int tl, int tr, int br, int bl) {
        if (w <= 0f || h <= 0f) return;
        if (buf == null) { batch(ctx, () -> gradientRect(ctx, x, y, w, h, tl, tr, br, bl)); return; }
        refreshMatrix();
        quad(x, y, apply(tl), x, y + h, apply(bl), x + w, y + h, apply(br), x + w, y, apply(tr));
    }

    public static void round(DrawContext ctx, float x, float y, float w, float h, float r, int color) {
        round(ctx, x, y, w, h, r, r, r, r, color, color, true);
    }

    public static void roundGradient(DrawContext ctx, float x, float y, float w, float h, float r, int from, int to, boolean vertical) {
        round(ctx, x, y, w, h, r, r, r, r, from, to, vertical);
    }

    /** Anti-aliased rounded rectangle with per-corner radii and an optional linear gradient. */
    public static void round(DrawContext ctx, float x, float y, float w, float h, float tl, float tr, float br, float bl,
                             int from, int to, boolean vertical) {
        if (w <= 0.01f || h <= 0.01f) return;
        if (buf == null) { batch(ctx, () -> round(ctx, x, y, w, h, tl, tr, br, bl, from, to, vertical)); return; }
        refreshMatrix();
        int cf = apply(from), ct = apply(to);
        if (ColorUtil.alpha(cf) == 0 && ColorUtil.alpha(ct) == 0) return;
        setGradient(cf, ct, vertical, vertical ? y : x, vertical ? h : w);
        float feather = px();
        int seg = segments(Math.max(Math.max(tl, tr), Math.max(br, bl)) + feather);
        int n = path(AX, AY, x, y, w, h, tl, tr, br, bl, 0f, seg);
        for (int i = 0; i < n; i++) AC[i] = gradientAt(AX[i], AY[i]);
        float cx = x + w / 2f, cy = y + h / 2f;
        int cc = gradientAt(cx, cy);
        for (int i = 0; i < n; i += 2) {
            int b = (i + 1) % n, c = (i + 2) % n;
            quad(cx, cy, cc, AX[i], AY[i], AC[i], AX[b], AY[b], AC[b], AX[c], AY[c], AC[c]);
        }
        path(BX, BY, x, y, w, h, tl, tr, br, bl, feather, seg);
        ringBetween(n, true);
    }

    /** Inside stroke of a rounded rectangle. */
    public static void outline(DrawContext ctx, float x, float y, float w, float h, float r, float width, int color) {
        outline(ctx, x, y, w, h, r, width, color, color, true);
    }

    public static void outline(DrawContext ctx, float x, float y, float w, float h, float r, float width, int from, int to,
                               boolean vertical) {
        if (w <= 0.01f || h <= 0.01f) return;
        if (buf == null) { batch(ctx, () -> outline(ctx, x, y, w, h, r, width, from, to, vertical)); return; }
        refreshMatrix();
        int cf = apply(from), ct = apply(to);
        if (ColorUtil.alpha(cf) == 0 && ColorUtil.alpha(ct) == 0) return;
        setGradient(cf, ct, vertical, vertical ? y : x, vertical ? h : w);
        float feather = px();
        float wd = Math.max(width, feather * 0.75f);
        int seg = segments(r + feather);
        // stroke body
        int n = path(AX, AY, x, y, w, h, r, r, r, r, -wd, seg);
        for (int i = 0; i < n; i++) AC[i] = gradientAt(AX[i], AY[i]);
        path(BX, BY, x, y, w, h, r, r, r, r, 0f, seg);
        solidRing(n);
        // inner feather
        path(BX, BY, x, y, w, h, r, r, r, r, -wd - feather, seg);
        ringBetween(n, true);
        // outer feather
        n = path(AX, AY, x, y, w, h, r, r, r, r, 0f, seg);
        for (int i = 0; i < n; i++) AC[i] = gradientAt(AX[i], AY[i]);
        path(BX, BY, x, y, w, h, r, r, r, r, feather, seg);
        ringBetween(n, true);
    }

    /**
     * Soft light around a rounded rectangle, fading out over {@code spread} units. Only the
     * outside is painted, so it can sit behind translucent panels without darkening them.
     */
    public static void glow(DrawContext ctx, float x, float y, float w, float h, float r, float spread, int color) {
        if (spread <= 0f || w <= 0f || h <= 0f) return;
        if (buf == null) { batch(ctx, () -> glow(ctx, x, y, w, h, r, spread, color)); return; }
        refreshMatrix();
        int c = apply(color);
        int a = ColorUtil.alpha(c);
        if (a == 0) return;
        int seg = segments(r + spread);
        float[] stops = {0f, 0.22f, 0.5f, 1f};
        float[] alphas = {1f, 0.46f, 0.15f, 0f};
        for (int s = 0; s < 3; s++) {
            int n = path(AX, AY, x, y, w, h, r, r, r, r, spread * stops[s], seg);
            int ca = ColorUtil.withAlpha(c, Math.round(a * alphas[s]));
            for (int i = 0; i < n; i++) AC[i] = ca;
            path(BX, BY, x, y, w, h, r, r, r, r, spread * stops[s + 1], seg);
            int cb = ColorUtil.withAlpha(c, Math.round(a * alphas[s + 1]));
            ringTo(n, cb);
        }
    }

    /** A drop shadow: a glow offset downwards, with a filled core under the shape. */
    public static void shadow(DrawContext ctx, float x, float y, float w, float h, float r, float spread, int color) {
        if (buf == null) { batch(ctx, () -> shadow(ctx, x, y, w, h, r, spread, color)); return; }
        float oy = spread * 0.35f;
        glow(ctx, x, y + oy, w, h, r, spread, color);
    }

    // ------------------------------------------------------------------ circles and arcs

    public static void circle(DrawContext ctx, float cx, float cy, float radius, int color) {
        if (radius <= 0f) return;
        round(ctx, cx - radius, cy - radius, radius * 2f, radius * 2f, radius, radius, radius, radius, color, color, true);
    }

    /** A small dot with a soft halo, used for particles and status lights. */
    public static void glowDot(DrawContext ctx, float cx, float cy, float radius, float halo, int color) {
        if (buf == null) { batch(ctx, () -> glowDot(ctx, cx, cy, radius, halo, color)); return; }
        if (halo > 0f) glow(ctx, cx - radius, cy - radius, radius * 2f, radius * 2f, radius, halo, ColorUtil.mulAlpha(color, 0.55f));
        circle(ctx, cx, cy, radius, color);
    }

    public static void ring(DrawContext ctx, float cx, float cy, float radius, float thickness, int color) {
        arc(ctx, cx, cy, radius, thickness, 0f, 360f, color);
    }

    /**
     * Stroked arc. Angles are in degrees, clockwise on screen, 0 pointing right.
     */
    public static void arc(DrawContext ctx, float cx, float cy, float radius, float thickness, float startDeg, float endDeg,
                           int color) {
        if (radius <= 0f || thickness <= 0f || endDeg == startDeg) return;
        if (buf == null) { batch(ctx, () -> arc(ctx, cx, cy, radius, thickness, startDeg, endDeg, color)); return; }
        refreshMatrix();
        int c = apply(color);
        if (ColorUtil.alpha(c) == 0) return;
        int t = c & 0x00FFFFFF;
        float f = px();
        float span = endDeg - startDeg;
        int steps = Math.max(6, Math.min(96, (int) Math.ceil(Math.abs(span) / 360f * (radius * phys * 1.2f + 16f))));
        float ri = Math.max(0f, radius - thickness / 2f), ro = radius + thickness / 2f;
        float r0 = Math.max(0f, ri - f), r3 = ro + f;
        double prev = Math.toRadians(startDeg);
        float pc = (float) Math.cos(prev), ps = (float) Math.sin(prev);
        for (int i = 1; i <= steps; i++) {
            double a = Math.toRadians(startDeg + span * i / steps);
            float nc = (float) Math.cos(a), ns = (float) Math.sin(a);
            quad(cx + pc * ri, cy + ps * ri, c, cx + pc * ro, cy + ps * ro, c, cx + nc * ro, cy + ns * ro, c, cx + nc * ri, cy + ns * ri, c);
            quad(cx + pc * ro, cy + ps * ro, c, cx + pc * r3, cy + ps * r3, t, cx + nc * r3, cy + ns * r3, t, cx + nc * ro, cy + ns * ro, c);
            quad(cx + pc * r0, cy + ps * r0, t, cx + pc * ri, cy + ps * ri, c, cx + nc * ri, cy + ns * ri, c, cx + nc * r0, cy + ns * r0, t);
            pc = nc;
            ps = ns;
        }
    }

    /** Filled star (points &gt;= 3), used for sparks and highlights. */
    public static void star(DrawContext ctx, float cx, float cy, float outer, float inner, int points, float rotationDeg, int color) {
        if (buf == null) { batch(ctx, () -> star(ctx, cx, cy, outer, inner, points, rotationDeg, color)); return; }
        refreshMatrix();
        int c = apply(color);
        if (ColorUtil.alpha(c) == 0) return;
        int n = points * 2;
        double step = Math.PI / points;
        double base = Math.toRadians(rotationDeg) - Math.PI / 2;
        float px0 = 0, py0 = 0;
        for (int i = 0; i <= n; i++) {
            float r = (i % 2 == 0) ? outer : inner;
            double a = base + step * i;
            float px = cx + (float) Math.cos(a) * r, py = cy + (float) Math.sin(a) * r;
            if (i > 0) tri(cx, cy, c, px0, py0, c, px, py, c);
            px0 = px;
            py0 = py;
        }
    }

    public static void triangle(DrawContext ctx, float x0, float y0, float x1, float y1, float x2, float y2, int color) {
        if (buf == null) { batch(ctx, () -> triangle(ctx, x0, y0, x1, y1, x2, y2, color)); return; }
        refreshMatrix();
        int c = apply(color);
        tri(x0, y0, c, x1, y1, c, x2, y2, c);
    }

    /** Triangle with a colour per corner, for faceted decorations like ice crystals. */
    public static void triangle(DrawContext ctx, float x0, float y0, int c0, float x1, float y1, int c1, float x2, float y2, int c2) {
        if (buf == null) { batch(ctx, () -> triangle(ctx, x0, y0, c0, x1, y1, c1, x2, y2, c2)); return; }
        refreshMatrix();
        tri(x0, y0, apply(c0), x1, y1, apply(c1), x2, y2, apply(c2));
    }

    // ------------------------------------------------------------------ lines

    /** Anti-aliased line with round caps. */
    public static void line(DrawContext ctx, float x1, float y1, float x2, float y2, float width, int color) {
        line(ctx, x1, y1, x2, y2, width, color, true);
    }

    public static void line(DrawContext ctx, float x1, float y1, float x2, float y2, float width, int color, boolean caps) {
        if (buf == null) { batch(ctx, () -> line(ctx, x1, y1, x2, y2, width, color, caps)); return; }
        refreshMatrix();
        int c = apply(color);
        if (ColorUtil.alpha(c) == 0) return;
        int t = c & 0x00FFFFFF;
        float dx = x2 - x1, dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.0001f) return;
        float nx = -dy / len, ny = dx / len;
        float f = px();
        float hw = Math.max(width, f * 0.8f) / 2f;
        float ax = nx * hw, ay = ny * hw, bx = nx * (hw + f), by = ny * (hw + f);
        quad(x1 - ax, y1 - ay, c, x1 + ax, y1 + ay, c, x2 + ax, y2 + ay, c, x2 - ax, y2 - ay, c);
        quad(x1 + ax, y1 + ay, c, x1 + bx, y1 + by, t, x2 + bx, y2 + by, t, x2 + ax, y2 + ay, c);
        quad(x1 - bx, y1 - by, t, x1 - ax, y1 - ay, c, x2 - ax, y2 - ay, c, x2 - bx, y2 - by, t);
        if (caps) {
            capAt(x1, y1, hw, dx / len, dy / len, -1, c, t, f);
            capAt(x2, y2, hw, dx / len, dy / len, 1, c, t, f);
        }
    }

    // Half-disc cap pointing along +/- the line direction.
    private static void capAt(float x, float y, float hw, float dx, float dy, int dir, int c, int t, float f) {
        int steps = Math.max(3, Math.min(10, (int) (hw * phys) + 2));
        double base = Math.atan2(dy * dir, dx * dir) - Math.PI / 2;
        float pc = (float) Math.cos(base), ps = (float) Math.sin(base);
        for (int i = 1; i <= steps; i++) {
            double a = base + Math.PI * i / steps;
            float nc = (float) Math.cos(a), ns = (float) Math.sin(a);
            tri(x, y, c, x + pc * hw, y + ps * hw, c, x + nc * hw, y + ns * hw, c);
            float ro = hw + f;
            quad(x + pc * hw, y + ps * hw, c, x + pc * ro, y + ps * ro, t, x + nc * ro, y + ns * ro, t, x + nc * hw, y + ns * hw, c);
            pc = nc;
            ps = ns;
        }
    }

    // ------------------------------------------------------------------ vector shapes

    /**
     * Draws a vector {@link Shape} (in its own units) scaled by {@code k} at (ox, oy), each part
     * coloured by its palette tone. Edges get the same one-pixel feather as everything else.
     */
    public static void shape(DrawContext ctx, Shape s, float ox, float oy, float k, int[] palette) {
        parts(ctx, s.parts, ox, oy, k, palette);
    }

    public static void parts(DrawContext ctx, java.util.List<Part> parts, float ox, float oy, float k, int[] palette) {
        if (buf == null) { batch(ctx, () -> parts(ctx, parts, ox, oy, k, palette)); return; }
        refreshMatrix();
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            int c = p.tone >= 0 && palette != null && p.tone < palette.length ? palette[p.tone] : 0;
            emitPart(p, ox, oy, k, c);
        }
    }

    private static void emitPart(Part p, float ox, float oy, float k, int color) {
        boolean grad = p.tone < 0;
        int c = apply(color);
        if (!grad && ColorUtil.alpha(c) == 0) return;
        float[] t = p.tris;
        for (int i = 0; i + 5 < t.length; i += 6) {
            int c0 = grad ? apply(p.colorAt(t[i], t[i + 1])) : c;
            int c1 = grad ? apply(p.colorAt(t[i + 2], t[i + 3])) : c;
            int c2 = grad ? apply(p.colorAt(t[i + 4], t[i + 5])) : c;
            tri(ox + t[i] * k, oy + t[i + 1] * k, c0, ox + t[i + 2] * k, oy + t[i + 3] * k, c1, ox + t[i + 4] * k, oy + t[i + 5] * k, c2);
        }
        float f = px();
        for (float[] l : p.loops) {
            int n = l.length / 4;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                float xi = ox + l[i * 4] * k, yi = oy + l[i * 4 + 1] * k, xj = ox + l[j * 4] * k, yj = oy + l[j * 4 + 1] * k;
                int ci = grad ? apply(p.colorAt(l[i * 4], l[i * 4 + 1])) : c;
                int cj = grad ? apply(p.colorAt(l[j * 4], l[j * 4 + 1])) : c;
                quad(xi, yi, ci, xi + l[i * 4 + 2] * f, yi + l[i * 4 + 3] * f, ci & 0x00FFFFFF,
                        xj + l[j * 4 + 2] * f, yj + l[j * 4 + 3] * f, cj & 0x00FFFFFF, xj, yj, cj);
            }
        }
    }

    /**
     * A convex polygon with a colour per point (no feather), e.g. one strip of a light sweep
     * already clipped to the window.
     */
    public static void convex(DrawContext ctx, float[] xs, float[] ys, int[] cs, int n) {
        if (n < 3) return;
        if (buf == null) { batch(ctx, () -> convex(ctx, xs, ys, cs, n)); return; }
        refreshMatrix();
        int c0 = apply(cs[0]);
        for (int i = 1; i + 1 < n; i++) tri(xs[0], ys[0], c0, xs[i], ys[i], apply(cs[i]), xs[i + 1], ys[i + 1], apply(cs[i + 1]));
    }

    /** Draws {@link Sheen} geometry into the current batch. */
    public static Sheen.Sink sink(DrawContext ctx) {
        return new Sheen.Sink() {
            @Override
            public void convex(float[] xs, float[] ys, int[] cs, int n) { Render2D.convex(ctx, xs, ys, cs, n); }

            @Override
            public void quad(float x0, float y0, int c0, float x1, float y1, int c1, float x2, float y2, int c2, float x3, float y3, int c3) {
                quad4(ctx, x0, y0, c0, x1, y1, c1, x2, y2, c2, x3, y3, c3);
            }
        };
    }

    /** A quad with a colour per corner, in order around it. */
    public static void quad4(DrawContext ctx, float x0, float y0, int c0, float x1, float y1, int c1,
                             float x2, float y2, int c2, float x3, float y3, int c3) {
        if (buf == null) { batch(ctx, () -> quad4(ctx, x0, y0, c0, x1, y1, c1, x2, y2, c2, x3, y3, c3)); return; }
        refreshMatrix();
        quad(x0, y0, apply(c0), x1, y1, apply(c1), x2, y2, apply(c2), x3, y3, apply(c3));
    }

    // ------------------------------------------------------------------ path helpers

    private static int segments(float radius) {
        if (radius <= 0.0001f) return 0;
        return Math.max(2, Math.min(MAX_SEG, Math.round(radius * phys * 0.5f) + 2));
    }

    /**
     * Writes the outline of a rounded rectangle, offset outward by {@code d} (negative = inward),
     * clockwise from the top-left corner. Every call with the same {@code seg} returns the same
     * number of points, so two paths can be stitched into a ring.
     */
    private static int path(float[] ox, float[] oy, float x, float y, float w, float h,
                            float tl, float tr, float br, float bl, float d, int seg) {
        float max = Math.min(w, h) / 2f;
        tl = Math.min(Math.max(tl, 0f), max);
        tr = Math.min(Math.max(tr, 0f), max);
        br = Math.min(Math.max(br, 0f), max);
        bl = Math.min(Math.max(bl, 0f), max);
        float l = x - d, t = y - d, r = x + w + d, b = y + h + d;
        if (r < l) { float m = (l + r) / 2f; l = m; r = m; }
        if (b < t) { float m = (t + b) / 2f; t = m; b = m; }
        int i = 0;
        i = corner(ox, oy, i, l, t, Math.max(0f, tl + d), 1, 1, 180f, seg);
        i = corner(ox, oy, i, r, t, Math.max(0f, tr + d), -1, 1, 270f, seg);
        i = corner(ox, oy, i, r, b, Math.max(0f, br + d), -1, -1, 0f, seg);
        i = corner(ox, oy, i, l, b, Math.max(0f, bl + d), 1, -1, 90f, seg);
        return i;
    }

    private static int corner(float[] ox, float[] oy, int i, float px, float py, float rr, int sx, int sy, float startDeg, int seg) {
        float cx = px + sx * rr, cy = py + sy * rr;
        for (int s = 0; s <= seg; s++) {
            double a = Math.toRadians(startDeg + (seg == 0 ? 0f : 90f * s / seg));
            ox[i] = cx + (float) Math.cos(a) * rr;
            oy[i] = cy + (float) Math.sin(a) * rr;
            i++;
        }
        return i;
    }

    /** Ring from path A (colours AC) to path B (same colours, fully transparent). */
    private static void ringBetween(int n, boolean fadeOut) {
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            int ci = AC[i], cj = AC[j];
            int ti = fadeOut ? ci & 0x00FFFFFF : ci, tj = fadeOut ? cj & 0x00FFFFFF : cj;
            quad(AX[i], AY[i], ci, BX[i], BY[i], ti, BX[j], BY[j], tj, AX[j], AY[j], cj);
        }
    }

    private static void solidRing(int n) { ringBetween(n, false); }

    private static void ringTo(int n, int outer) {
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            quad(AX[i], AY[i], AC[i], BX[i], BY[i], outer, BX[j], BY[j], outer, AX[j], AY[j], AC[j]);
        }
    }

    private static void setGradient(int a, int b, boolean vertical, float start, float len) {
        gA = a;
        gB = b;
        gVertical = vertical;
        gStart = start;
        gLen = Math.max(0.0001f, len);
    }

    private static int gradientAt(float x, float y) {
        if (gA == gB) return gA;
        float t = ((gVertical ? y : x) - gStart) / gLen;
        return ColorUtil.lerp(gA, gB, Math.max(0f, Math.min(1f, t)));
    }
}
