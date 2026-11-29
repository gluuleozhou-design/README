package dev.wraith.render.vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Builds a {@link Shape} from paths and primitives. Pure geometry (no Minecraft classes), so the
 * same pictures can be drawn in game and rendered offline.
 * <p>
 * Paths are built with {@link #move}/{@link #line}/{@link #quad}/{@link #cubic}/{@link #arc} and
 * filled with {@link #fill}. A transform (rotate, mirror, scale, translate) applies to every
 * point added after it is set. {@link #split} shades the next fill in two tones on either side of
 * a line, the flat two-tone look of Wraith's icons.
 */
public final class ShapeBuilder {
    private static final int CURVE_SEG = 10;

    private final List<Part> parts = new ArrayList<>();
    private float[] px = new float[128], py = new float[128];
    private int pn;
    private float lx, ly;

    // x' = a*x + c*y + e ; y' = b*x + d*y + f
    private float ta = 1f, tb = 0f, tc = 0f, td = 1f, te = 0f, tf = 0f;

    /** Tone that drops a part (for {@link #split} when only one side is wanted). */
    public static final int NONE = -2;

    private boolean split;
    private int splitTone;
    private final float[] clips = new float[32];
    private int nclip;
    private float sax, say, sbx, sby;

    private boolean grad;
    private int gc0, gc1;
    private float gx, gy, gdx, gdy;

    // line-art mode: pieces are recorded and outlined at build()
    private final boolean outline;
    private final List<Outliner.Item> items = new ArrayList<>();
    private boolean shadingNext;
    /** Stroke width of line art, in the shape's units (16 across an icon). */
    public static final float OUTLINE_WIDTH = 1.05f;
    /** Pieces no wider than this stay solid dots in line art. */
    private static final float DOT_SIZE = 2.0f;
    /** Bars (capsules, brush strokes) up to this thick become single lines in line art. */
    private static final float THIN_BAR = 1.75f;

    public ShapeBuilder() { this(false); }

    /**
     * @param outline line art: every fill is recorded as a piece and {@link #build} draws their
     *                outlines (see {@link Outliner}); split shading is ignored
     */
    public ShapeBuilder(boolean outline) { this.outline = outline; }

    /** True when this builder makes line art (a picture can adjust a detail for it). */
    public boolean lineArt() { return outline; }

    /** In line art, the next fill is shading only and is left out (no effect on filled pictures). */
    public ShapeBuilder shading() {
        shadingNext = outline;
        return this;
    }

    private void record(float[] x, float[] y, int n) {
        float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = -Float.MAX_VALUE, d = -Float.MAX_VALUE;
        float[] l = new float[n * 2];
        for (int i = 0; i < n; i++) {
            l[i * 2] = x[i];
            l[i * 2 + 1] = y[i];
            a = Math.min(a, x[i]); c = Math.max(c, x[i]);
            b = Math.min(b, y[i]); d = Math.max(d, y[i]);
        }
        boolean dot = Math.max(c - a, d - b) <= DOT_SIZE;
        items.add(new Outliner.Item(dot ? Outliner.DOT : Outliner.REGION, new float[][]{l}));
    }

    private void recordLine(float... localXY) {
        float[] l = new float[localXY.length];
        for (int i = 0; i + 1 < localXY.length; i += 2) {
            l[i] = tx(localXY[i], localXY[i + 1]);
            l[i + 1] = ty(localXY[i], localXY[i + 1]);
        }
        items.add(new Outliner.Item(Outliner.LINE, new float[][]{l}));
    }

    private void resetMods() {
        split = false;
        grad = false;
        nclip = 0;
        shadingNext = false;
    }

    // ------------------------------------------------------------------ transform

    public ShapeBuilder identity() {
        ta = 1f; tb = 0f; tc = 0f; td = 1f; te = 0f; tf = 0f;
        return this;
    }

    /** Applies {@code m} (a b c d e f, as above) before the current transform. */
    private ShapeBuilder pre(float a, float b, float c, float d, float e, float f) {
        float na = ta * a + tc * b, nb = tb * a + td * b;
        float nc = ta * c + tc * d, nd = tb * c + td * d;
        float ne = ta * e + tc * f + te, nf = tb * e + td * f + tf;
        ta = na; tb = nb; tc = nc; td = nd; te = ne; tf = nf;
        return this;
    }

    public ShapeBuilder translate(float x, float y) { return pre(1, 0, 0, 1, x, y); }

    /** Rotates by {@code deg} (clockwise on screen) about (cx, cy). */
    public ShapeBuilder rotate(float deg, float cx, float cy) {
        double r = Math.toRadians(deg);
        float cs = (float) Math.cos(r), sn = (float) Math.sin(r);
        translate(cx, cy);
        pre(cs, sn, -sn, cs, 0, 0);
        return translate(-cx, -cy);
    }

    public ShapeBuilder scale(float sx, float sy, float cx, float cy) {
        translate(cx, cy);
        pre(sx, 0, 0, sy, 0, 0);
        return translate(-cx, -cy);
    }

    /** Mirrors left-right about x = cx. */
    public ShapeBuilder mirror(float cx) { return scale(-1f, 1f, cx, 0f); }

    private float tx(float x, float y) { return ta * x + tc * y + te; }

    private float ty(float x, float y) { return tb * x + td * y + tf; }

    // ------------------------------------------------------------------ paths

    private void add(float x, float y) {
        if (pn == px.length) {
            px = Arrays.copyOf(px, pn * 2);
            py = Arrays.copyOf(py, pn * 2);
        }
        px[pn] = tx(x, y);
        py[pn++] = ty(x, y);
        lx = x;
        ly = y;
    }

    public ShapeBuilder move(float x, float y) {
        pn = 0;
        add(x, y);
        return this;
    }

    public ShapeBuilder line(float x, float y) {
        add(x, y);
        return this;
    }

    public ShapeBuilder quad(float cx, float cy, float x, float y) {
        float x0 = lx, y0 = ly;
        for (int i = 1; i <= CURVE_SEG; i++) {
            float t = i / (float) CURVE_SEG, u = 1f - t;
            add(u * u * x0 + 2 * u * t * cx + t * t * x, u * u * y0 + 2 * u * t * cy + t * t * y);
        }
        return this;
    }

    public ShapeBuilder cubic(float c1x, float c1y, float c2x, float c2y, float x, float y) {
        float x0 = lx, y0 = ly;
        int seg = CURVE_SEG + 4;
        for (int i = 1; i <= seg; i++) {
            float t = i / (float) seg, u = 1f - t;
            float a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
            add(a * x0 + b * c1x + c * c2x + d * x, a * y0 + b * c1y + c * c2y + d * y);
        }
        return this;
    }

    /** Points along a circle from {@code a0} to {@code a1} degrees (0 = right, clockwise on screen). */
    public ShapeBuilder arc(float cx, float cy, float r, float a0, float a1) { return earc(cx, cy, r, r, a0, a1); }

    public ShapeBuilder earc(float cx, float cy, float rx, float ry, float a0, float a1) {
        int seg = Math.max(3, (int) Math.ceil(Math.abs(a1 - a0) / 10f));
        for (int i = 0; i <= seg; i++) {
            double a = Math.toRadians(a0 + (a1 - a0) * i / seg);
            add(cx + (float) Math.cos(a) * rx, cy + (float) Math.sin(a) * ry);
        }
        return this;
    }

    // ------------------------------------------------------------------ modifiers for the next fill

    /**
     * Shades the next fill in two tones: its own tone on the left of the line a-b (walking from a
     * to b on screen), {@code rightTone} on the right. The line is in local coordinates.
     */
    public ShapeBuilder split(int rightTone, float ax, float ay, float bx, float by) {
        split = true;
        splitTone = rightTone;
        sax = tx(ax, ay); say = ty(ax, ay);
        sbx = tx(bx, by); sby = ty(bx, by);
        return this;
    }

    /** Keeps only the part of the next fill on the left of the line a-b (several stack). */
    public ShapeBuilder clip(float ax, float ay, float bx, float by) {
        if (nclip + 4 <= clips.length) {
            clips[nclip++] = tx(ax, ay);
            clips[nclip++] = ty(ax, ay);
            clips[nclip++] = tx(bx, by);
            clips[nclip++] = ty(bx, by);
        }
        return this;
    }

    /** The next fill uses a gradient from {@code c0} at (x0, y0) to {@code c1} at (x1, y1). */
    public ShapeBuilder gradient(int c0, int c1, float x0, float y0, float x1, float y1) {
        grad = true;
        gc0 = c0;
        gc1 = c1;
        float ax = tx(x0, y0), ay = ty(x0, y0), bx = tx(x1, y1), by = ty(x1, y1);
        float dx = bx - ax, dy = by - ay, l2 = Math.max(1e-6f, dx * dx + dy * dy);
        gx = ax;
        gy = ay;
        gdx = dx / l2;
        gdy = dy / l2;
        return this;
    }

    // ------------------------------------------------------------------ filling

    /** Fills the current path with {@code tone} (or the pending gradient). */
    public ShapeBuilder fill(int tone) {
        float[] x = Arrays.copyOf(px, pn), y = Arrays.copyOf(py, pn);
        int n = Geom.dedupe(x, y, pn);
        pn = 0;
        for (int c = 0; c < nclip && n >= 3; c += 4) {
            float[] ox = new float[n * 2 + 4], oy = new float[n * 2 + 4];
            n = Geom.clip(x, y, n, clips[c], clips[c + 1], clips[c + 2], clips[c + 3], false, ox, oy);
            x = ox;
            y = oy;
        }
        nclip = 0;
        if (outline) {
            boolean skip = shadingNext || (tone == NONE && (!split || splitTone == NONE));
            if (!skip && split && (tone == NONE || splitTone == NONE)) {
                // only one side of the split is drawn: that side is the piece
                float[] ox = new float[n * 2 + 4], oy = new float[n * 2 + 4];
                n = Geom.clip(x, y, n, sax, say, sbx, sby, tone == NONE, ox, oy);
                x = ox;
                y = oy;
            }
            resetMods();
            if (!skip) {
                n = Geom.dedupe(x, y, n);
                if (n >= 3 && Math.abs(Geom.area2(x, y, n)) > 1e-6f) record(x, y, n);
            }
            return this;
        }
        if (split) {
            split = false;
            float[] ox = new float[n * 2 + 4], oy = new float[n * 2 + 4];
            int m = Geom.clip(x, y, n, sax, say, sbx, sby, false, ox, oy);
            addPolygon(tone, ox, oy, m);
            m = Geom.clip(x, y, n, sax, say, sbx, sby, true, ox, oy);
            addPolygon(splitTone, ox, oy, m);
        } else {
            addPolygon(tone, x, y, n);
        }
        grad = false;
        return this;
    }

    private void addPolygon(int tone, float[] x, float[] y, int n) {
        if (tone == NONE) return;
        n = Geom.dedupe(x, y, n);
        if (n < 3 || Math.abs(Geom.area2(x, y, n)) < 1e-6f) return;
        float[] tris = Geom.triangulate(x, y, n);
        if (tris.length == 0) return;
        Part p = new Part(grad ? -1 : tone, tris, new float[][]{Geom.loop(x, y, n, false)});
        applyGradient(p);
        parts.add(p);
    }

    private void applyGradient(Part p) {
        if (!grad) return;
        p.c0 = gc0;
        p.c1 = gc1;
        p.gx = gx;
        p.gy = gy;
        p.gdx = gdx;
        p.gdy = gdy;
    }

    public ShapeBuilder poly(int tone, float... xy) {
        move(xy[0], xy[1]);
        for (int i = 2; i + 1 < xy.length; i += 2) line(xy[i], xy[i + 1]);
        return fill(tone);
    }

    /** A polygon with every corner rounded by {@code r}. */
    public ShapeBuilder rpoly(int tone, float r, float... xy) {
        float[] radii = new float[xy.length / 2];
        Arrays.fill(radii, r);
        return rpolyv(tone, radii, xy);
    }

    /** A polygon with its own corner radius per vertex (0 = sharp). */
    public ShapeBuilder rpolyv(int tone, float[] radii, float... xy) {
        float[] pts = rounded(radii, xy);
        move(pts[0], pts[1]);
        for (int i = 2; i + 1 < pts.length; i += 2) line(pts[i], pts[i + 1]);
        return fill(tone);
    }

    /** Local points of a polygon with rounded corners (same count for the same vertex count). */
    private static float[] rounded(float[] radii, float[] v) {
        int n = v.length / 2;
        int per = 7;
        float[] out = new float[n * (per + 1) * 2];
        int o = 0;
        for (int i = 0; i < n; i++) {
            int p = (i + n - 1) % n, q = (i + 1) % n;
            float x = v[i * 2], y = v[i * 2 + 1];
            float r = radii[i];
            float ex0 = v[p * 2] - x, ey0 = v[p * 2 + 1] - y, ex1 = v[q * 2] - x, ey1 = v[q * 2 + 1] - y;
            float l0 = (float) Math.sqrt(ex0 * ex0 + ey0 * ey0), l1 = (float) Math.sqrt(ex1 * ex1 + ey1 * ey1);
            float d0 = Math.min(r, l0 * 0.5f), d1 = Math.min(r, l1 * 0.5f);
            float axp = x + ex0 / Math.max(l0, 1e-6f) * d0, ayp = y + ey0 / Math.max(l0, 1e-6f) * d0;
            float bxp = x + ex1 / Math.max(l1, 1e-6f) * d1, byp = y + ey1 / Math.max(l1, 1e-6f) * d1;
            for (int s = 0; s <= per; s++) {
                float t = s / (float) per, u = 1f - t;
                out[o++] = u * u * axp + 2 * u * t * x + t * t * bxp;
                out[o++] = u * u * ayp + 2 * u * t * y + t * t * byp;
            }
        }
        return out;
    }

    public ShapeBuilder rrect(int tone, float x, float y, float w, float h, float r) {
        return rpoly(tone, r, x, y, x + w, y, x + w, y + h, x, y + h);
    }

    public ShapeBuilder circle(int tone, float cx, float cy, float r) { return ellipse(tone, cx, cy, r, r); }

    public ShapeBuilder ellipse(int tone, float cx, float cy, float rx, float ry) {
        pn = 0;
        int seg = Math.max(16, (int) (Math.max(rx, ry) * 5f));
        for (int i = 0; i < seg; i++) {
            double a = Math.PI * 2 * i / seg;
            add(cx + (float) Math.cos(a) * rx, cy + (float) Math.sin(a) * ry);
        }
        return fill(tone);
    }

    /** A thick line with round ends. */
    public ShapeBuilder capsule(int tone, float x1, float y1, float x2, float y2, float w) {
        if (outline && w <= THIN_BAR && tone != NONE) {
            if (!shadingNext) recordLine(x1, y1, x2, y2);
            resetMods();
            return this;
        }
        float ang = (float) Math.toDegrees(Math.atan2(y2 - y1, x2 - x1));
        float r = w / 2f;
        pn = 0;
        earc(x2, y2, r, r, ang - 90f, ang + 90f);
        earc(x1, y1, r, r, ang + 90f, ang + 270f);
        return fill(tone);
    }

    /** A filled sector of a ring, from {@code a0} to {@code a1} degrees (clockwise on screen). */
    public ShapeBuilder arcBand(int tone, float cx, float cy, float rOuter, float rInner, float a0, float a1) {
        if (outline && rOuter - rInner <= THIN_BAR) {
            // a thin arc: one line along its middle
            if (!shadingNext && tone != NONE) {
                float rm = (rOuter + rInner) / 2f;
                int seg = Math.max(3, (int) Math.ceil(Math.abs(a1 - a0) / 6f));
                float[] l = new float[(seg + 1) * 2];
                for (int i = 0; i <= seg; i++) {
                    double a = Math.toRadians(a0 + (a1 - a0) * i / seg);
                    l[i * 2] = cx + (float) Math.cos(a) * rm;
                    l[i * 2 + 1] = cy + (float) Math.sin(a) * rm;
                }
                recordLine(l);
            }
            resetMods();
            return this;
        }
        pn = 0;
        earc(cx, cy, rOuter, rOuter, a0, a1);
        earc(cx, cy, rInner, rInner, a1, a0);
        return fill(tone);
    }

    /** A circular ring (two half rings, so split shading and clips apply to it). */
    public ShapeBuilder ring(int tone, float cx, float cy, float rOuter, float rInner) {
        if (outline) {
            if (!shadingNext && tone != NONE) {
                pn = 0;
                earc(cx, cy, rOuter, rOuter, 0f, 360f);
                float[] o = loopOf();
                pn = 0;
                earc(cx, cy, rInner, rInner, 0f, 360f);
                float[] in = loopOf();
                pn = 0;
                items.add(new Outliner.Item(Outliner.REGION, new float[][]{o, in}));
            }
            resetMods();
            return this;
        }
        Object m = saveMods();
        arcBand(tone, cx, cy, rOuter, rInner, -90f, 90f);
        restoreMods(m);
        return arcBand(tone, cx, cy, rOuter, rInner, 90f, 270f);
    }

    private Object saveMods() {
        return new Object[]{split, splitTone, new float[]{sax, say, sbx, sby, gx, gy, gdx, gdy}, Arrays.copyOf(clips, nclip), grad, gc0, gc1};
    }

    private void restoreMods(Object o) {
        Object[] m = (Object[]) o;
        split = (Boolean) m[0];
        splitTone = (Integer) m[1];
        float[] f = (float[]) m[2];
        sax = f[0]; say = f[1]; sbx = f[2]; sby = f[3]; gx = f[4]; gy = f[5]; gdx = f[6]; gdy = f[7];
        float[] c = (float[]) m[3];
        System.arraycopy(c, 0, clips, 0, c.length);
        nclip = c.length;
        grad = (Boolean) m[4];
        gc0 = (Integer) m[5];
        gc1 = (Integer) m[6];
    }

    /** A ring between two rounded polygons with the same number of corners. */
    public ShapeBuilder rband(int tone, float rOuter, float[] outer, float rInner, float[] inner) {
        float[] ro = new float[outer.length / 2], ri = new float[inner.length / 2];
        Arrays.fill(ro, rOuter);
        Arrays.fill(ri, rInner);
        return band(tone, rounded(ro, outer), rounded(ri, inner));
    }

    /** The area between two loops with the same point count (local coordinates). */
    public ShapeBuilder band(int tone, float[] outer, float[] inner) {
        if (outline) {
            if (!shadingNext && tone != NONE) {
                float[] o = new float[outer.length], in = new float[inner.length];
                for (int i = 0; i + 1 < outer.length; i += 2) { o[i] = tx(outer[i], outer[i + 1]); o[i + 1] = ty(outer[i], outer[i + 1]); }
                for (int i = 0; i + 1 < inner.length; i += 2) { in[i] = tx(inner[i], inner[i + 1]); in[i + 1] = ty(inner[i], inner[i + 1]); }
                float thick = 0f;
                if (o.length == in.length) {
                    for (int i = 0; i + 1 < o.length; i += 2) thick = Math.max(thick, (float) Math.hypot(o[i] - in[i], o[i + 1] - in[i + 1]));
                }
                if (o.length == in.length && thick <= THIN_BAR) {
                    // a thin band: one closed line along its middle
                    float[] mid = new float[o.length];
                    for (int i = 0; i < o.length; i++) mid[i] = (o[i] + in[i]) / 2f;
                    items.add(new Outliner.Item(Outliner.LOOP, new float[][]{mid}));
                } else {
                    items.add(new Outliner.Item(Outliner.REGION, new float[][]{o, in}));
                }
            }
            resetMods();
            return this;
        }
        int n = outer.length / 2;
        float[] ox = new float[n], oy = new float[n], ix = new float[n], iy = new float[n];
        for (int i = 0; i < n; i++) {
            ox[i] = tx(outer[i * 2], outer[i * 2 + 1]); oy[i] = ty(outer[i * 2], outer[i * 2 + 1]);
            ix[i] = tx(inner[i * 2], inner[i * 2 + 1]); iy[i] = ty(inner[i * 2], inner[i * 2 + 1]);
        }
        float[] tris = new float[n * 12];
        int t = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float[] q = {ox[i], oy[i], ox[j], oy[j], ix[j], iy[j], ix[i], iy[i]};
            System.arraycopy(new float[]{q[0], q[1], q[2], q[3], q[4], q[5], q[0], q[1], q[4], q[5], q[6], q[7]}, 0, tris, t, 12);
            t += 12;
        }
        Part p = new Part(grad ? -1 : tone, tris, new float[][]{Geom.loop(ox, oy, n, false), Geom.loop(ix, iy, n, true)});
        applyGradient(p);
        grad = false;
        split = false;
        nclip = 0;
        parts.add(p);
        return this;
    }

    /**
     * A brush stroke along a polyline (local points), {@code w} wide in the middle and tapering
     * to {@code tip} at both ends.
     */
    public ShapeBuilder brush(int tone, float w, float tip, float... xy) {
        int n = xy.length / 2;
        if (n < 2) return this;
        if (outline) {
            if (!shadingNext && tone != NONE) {
                if (w <= THIN_BAR) recordLine(xy);
            }
            resetMods();
            return this;
        }
        float[] lx2 = new float[n], ly2 = new float[n], rx = new float[n], ry = new float[n];
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            float dx = xy[b * 2] - xy[a * 2], dy = xy[b * 2 + 1] - xy[a * 2 + 1];
            float l = (float) Math.sqrt(dx * dx + dy * dy);
            if (l < 1e-6f) l = 1e-6f;
            float nx = -dy / l, ny = dx / l;
            float t = i / (float) (n - 1);
            float hw = (tip + (w - tip) * (float) Math.sin(Math.PI * t)) / 2f;
            lx2[i] = xy[i * 2] + nx * hw; ly2[i] = xy[i * 2 + 1] + ny * hw;
            rx[i] = xy[i * 2] - nx * hw; ry[i] = xy[i * 2 + 1] - ny * hw;
        }
        pn = 0;
        for (int i = 0; i < n; i++) add(lx2[i], ly2[i]);
        for (int i = n - 1; i >= 0; i--) add(rx[i], ry[i]);
        return fill(tone);
    }

    public Shape build() {
        if (outline) return new Shape(Outliner.build(items, OUTLINE_WIDTH, Palette.BASE));
        return new Shape(parts);
    }

    /** The current path's points (already transformed) as x, y pairs, de-duplicated. */
    private float[] loopOf() {
        float[] x = Arrays.copyOf(px, pn), y = Arrays.copyOf(py, pn);
        int n = Geom.dedupe(x, y, pn);
        float[] l = new float[n * 2];
        for (int i = 0; i < n; i++) { l[i * 2] = x[i]; l[i * 2 + 1] = y[i]; }
        return l;
    }

    /** Parts added so far (to reuse one builder per frame without building a Shape). */
    public List<Part> parts() { return parts; }

    public void clear() {
        parts.clear();
        items.clear();
        shadingNext = false;
        pn = 0;
        split = false;
        grad = false;
        nclip = 0;
        identity();
    }
}
