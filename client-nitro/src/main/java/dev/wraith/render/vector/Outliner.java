package dev.wraith.render.vector;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a filled picture into line art: every piece is drawn as its outline only, in one colour,
 * with round ends. A piece drawn later hides the lines of earlier pieces under it (so a sword's
 * guard cuts across its blade instead of showing the blade through it), brush strokes and thin
 * bars become single centre lines, and pieces too small to have an inside stay solid dots. The
 * strokes are built once as ordinary filled parts, so they draw (and anti-alias) like any shape.
 */
final class Outliner {
    static final int REGION = 0, LINE = 1, DOT = 2, LOOP = 3;

    /** One recorded piece, in the shape's own units (already transformed). */
    static final class Item {
        final int kind;
        final float[][] loops; // REGION / DOT: closed loops (x, y, x, y, ...); LINE: one open polyline; LOOP: one closed line
        final float minX, minY, maxX, maxY;

        Item(int kind, float[][] loops) {
            this.kind = kind;
            this.loops = loops;
            float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = -Float.MAX_VALUE, d = -Float.MAX_VALUE;
            for (float[] l : loops) {
                for (int i = 0; i + 1 < l.length; i += 2) {
                    a = Math.min(a, l[i]); c = Math.max(c, l[i]);
                    b = Math.min(b, l[i + 1]); d = Math.max(d, l[i + 1]);
                }
            }
            minX = a; minY = b; maxX = c; maxY = d;
        }

        /** Inside (even-odd over its loops) and not right on an edge. */
        boolean covers(float x, float y, float margin) {
            if (kind == LINE || kind == LOOP || x < minX || x > maxX || y < minY || y > maxY) return false;
            boolean in = false;
            float best = Float.MAX_VALUE;
            for (float[] l : loops) {
                int n = l.length / 2;
                for (int i = 0, j = n - 1; i < n; j = i++) {
                    float xi = l[i * 2], yi = l[i * 2 + 1], xj = l[j * 2], yj = l[j * 2 + 1];
                    if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) in = !in;
                    best = Math.min(best, segDist2(x, y, xi, yi, xj, yj));
                }
            }
            return in && best > margin * margin;
        }
    }

    private static final float STEP = 0.12f, MARGIN = 0.05f;
    /** Pieces this small (a mace's triangles) are details: drawn with a finer line so they keep an inside. */
    private static final float DETAIL_SIZE = 4.2f, DETAIL_WIDTH = 0.72f;
    private static final int CAP_SEG = 6;

    private Outliner() {}

    static List<Part> build(List<Item> items, float width, int tone) {
        List<Part> out = new ArrayList<>();
        float hw = width / 2f;
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.kind == DOT) {
                float[] l = it.loops[0];
                float cx = (it.minX + it.maxX) / 2f, cy = (it.minY + it.maxY) / 2f;
                if (hidden(items, i, cx, cy)) continue;
                float[] x = new float[l.length / 2], y = new float[l.length / 2];
                for (int k = 0; k < x.length; k++) { x[k] = l[k * 2]; y[k] = l[k * 2 + 1]; }
                int n = Geom.dedupe(x, y, x.length);
                if (n < 3) continue;
                float[] tris = Geom.triangulate(x, y, n);
                if (tris.length > 0) out.add(new Part(tone, tris, new float[][]{Geom.loop(x, y, n, false)}));
                continue;
            }
            boolean closed = it.kind == REGION || it.kind == LOOP;
            boolean detail = it.kind == REGION && Math.max(it.maxX - it.minX, it.maxY - it.minY) <= DETAIL_SIZE;
            float w = detail ? Math.min(hw, DETAIL_WIDTH / 2f) : hw;
            for (float[] l : it.loops) {
                for (float[] run : visibleRuns(items, i, l, closed)) {
                    Part p = run.length >= 4 ? stroke(run, closed && isClosedRun(run), w, tone) : null;
                    if (p != null) out.add(p);
                }
            }
        }
        return out;
    }

    /** A whole loop comes back as a run ending on its first point. */
    private static boolean isClosedRun(float[] r) {
        int n = r.length;
        return n >= 8 && r[0] == r[n - 2] && r[1] == r[n - 1];
    }

    private static boolean hidden(List<Item> items, int self, float x, float y) {
        for (int j = self + 1; j < items.size(); j++) if (items.get(j).covers(x, y, MARGIN)) return true;
        return false;
    }

    /** The parts of a loop or line not hidden by later pieces, as polylines (a whole loop ends on its first point). */
    private static List<float[]> visibleRuns(List<Item> items, int self, float[] l, boolean closed) {
        // resample densely, keeping the original corners
        int n = l.length / 2;
        int segs = closed ? n : n - 1;
        List<float[]> pts = new ArrayList<>();
        for (int s = 0; s < segs; s++) {
            int a = s, b = (s + 1) % n;
            float ax = l[a * 2], ay = l[a * 2 + 1], bx = l[b * 2], by = l[b * 2 + 1];
            float len = (float) Math.hypot(bx - ax, by - ay);
            int k = Math.max(1, (int) Math.ceil(len / STEP));
            for (int t = 0; t < k; t++) pts.add(new float[]{ax + (bx - ax) * t / k, ay + (by - ay) * t / k});
        }
        if (!closed) pts.add(new float[]{l[(n - 1) * 2], l[(n - 1) * 2 + 1]});
        int m = pts.size();
        List<float[]> runs = new ArrayList<>();
        if (m < 2) return runs;
        boolean[] vis = new boolean[m];
        int visible = 0;
        for (int i = 0; i < m; i++) {
            vis[i] = !hidden(items, self, pts.get(i)[0], pts.get(i)[1]);
            if (vis[i]) visible++;
        }
        if (visible == 0) return runs;
        if (visible == m) {
            float[] r = new float[(m + (closed ? 1 : 0)) * 2];
            for (int i = 0; i < m; i++) { r[i * 2] = pts.get(i)[0]; r[i * 2 + 1] = pts.get(i)[1]; }
            if (closed) { r[m * 2] = r[0]; r[m * 2 + 1] = r[1]; }
            runs.add(r);
            return runs;
        }
        // start right after a hidden point so a closed loop's runs don't wrap in the middle
        int start = 0;
        if (closed) while (vis[start] || !vis[(start + 1) % m]) start = (start + 1) % m;
        int total = closed ? m : m;
        List<Float> cur = null;
        float[] prev = null;
        boolean prevVis = false;
        for (int c = 0; c <= total; c++) {
            if (!closed && c == total) break;
            int i = closed ? (start + c) % m : c;
            float[] p = pts.get(i);
            if (vis[i]) {
                if (cur == null) {
                    cur = new ArrayList<>();
                    if (prev != null && !prevVis) addPt(cur, edge(items, self, p, prev)); // exact start, where it comes out
                }
                addPt(cur, p);
            } else if (cur != null) {
                addPt(cur, edge(items, self, prev, p)); // exact end, where it goes under
                runs.add(toArray(cur));
                cur = null;
            }
            prev = p;
            prevVis = vis[i];
        }
        if (cur != null) runs.add(toArray(cur));
        return runs;
    }

    /** Between a visible and a hidden point: where the line goes under (bisection). */
    private static float[] edge(List<Item> items, int self, float[] vis, float[] hid) {
        float ax = vis[0], ay = vis[1], bx = hid[0], by = hid[1];
        for (int k = 0; k < 7; k++) {
            float mx = (ax + bx) / 2f, my = (ay + by) / 2f;
            if (hidden(items, self, mx, my)) { bx = mx; by = my; } else { ax = mx; ay = my; }
        }
        return new float[]{ax, ay};
    }

    private static void addPt(List<Float> l, float[] p) {
        int n = l.size();
        if (n >= 2 && Math.abs(l.get(n - 2) - p[0]) < 1e-4f && Math.abs(l.get(n - 1) - p[1]) < 1e-4f) return;
        l.add(p[0]);
        l.add(p[1]);
    }

    private static float[] toArray(List<Float> l) {
        float[] r = new float[l.size()];
        for (int i = 0; i < r.length; i++) r[i] = l.get(i);
        return r;
    }

    /** A stroke of half width {@code hw} along a polyline: round ends when open, a ring when closed. */
    private static Part stroke(float[] p, boolean closed, float hw, int tone) {
        int n = p.length / 2;
        if (closed) n--; // the repeated first point
        if (n < 2) return null;
        float[] lx = new float[n], ly = new float[n], rx = new float[n], ry = new float[n];
        for (int i = 0; i < n; i++) {
            int a = closed ? (i + n - 1) % n : Math.max(0, i - 1), b = closed ? (i + 1) % n : Math.min(n - 1, i + 1);
            float tx = p[b * 2] - p[a * 2], ty = p[b * 2 + 1] - p[a * 2 + 1];
            float tl = (float) Math.sqrt(tx * tx + ty * ty);
            if (tl < 1e-6f) { tx = 1f; ty = 0f; tl = 1f; }
            float nx = -ty / tl, ny = tx / tl;
            lx[i] = p[i * 2] + nx * hw; ly[i] = p[i * 2 + 1] + ny * hw;
            rx[i] = p[i * 2] - nx * hw; ry[i] = p[i * 2 + 1] - ny * hw;
        }
        List<float[]> tris = new ArrayList<>();
        int segs = closed ? n : n - 1;
        for (int i = 0; i < segs; i++) {
            int j = (i + 1) % n;
            tris.add(new float[]{lx[i], ly[i], lx[j], ly[j], rx[j], ry[j], lx[i], ly[i], rx[j], ry[j], rx[i], ry[i]});
        }
        if (closed) {
            float al = Math.abs(Geom.area2(lx, ly, n)), ar = Math.abs(Geom.area2(rx, ry, n));
            float[] ox = al >= ar ? lx : rx, oy = al >= ar ? ly : ry, ix = al >= ar ? rx : lx, iy = al >= ar ? ry : ly;
            return new Part(tone, flat(tris), new float[][]{Geom.loop(ox, oy, n, false), Geom.loop(ix, iy, n, true)});
        }
        // open: round caps, and one outline round the whole stroke for the feather
        float[] cx = new float[n * 2 + (CAP_SEG - 1) * 2], cy = new float[cx.length];
        int o = 0;
        for (int i = 0; i < n; i++) { cx[o] = lx[i]; cy[o++] = ly[i]; }
        o = cap(p, n - 1, n - 2, hw, cx, cy, o, tris, true);
        for (int i = n - 1; i >= 0; i--) { cx[o] = rx[i]; cy[o++] = ry[i]; }
        o = cap(p, 0, 1, hw, cx, cy, o, tris, false);
        int m = Geom.dedupe(cx, cy, o);
        return new Part(tone, flat(tris), new float[][]{Geom.loop(cx, cy, m, false)});
    }

    /** A half circle round the end point {@code e} (facing away from {@code from}); its inner points go into the outline. */
    private static int cap(float[] p, int e, int from, float hw, float[] cx, float[] cy, int o, List<float[]> tris, boolean end) {
        float ex = p[e * 2], ey = p[e * 2 + 1];
        float dx = ex - p[from * 2], dy = ey - p[from * 2 + 1];
        float dl = (float) Math.sqrt(dx * dx + dy * dy);
        if (dl < 1e-6f) { dx = 1f; dy = 0f; dl = 1f; }
        dx /= dl; dy /= dl;
        // from the side the outline arrives on, round the tip, to the other side
        float nx = -dy, ny = dx;
        float px0 = ex + nx * hw, py0 = ey + ny * hw;
        for (int s = 1; s <= CAP_SEG; s++) {
            double a = Math.PI * s / CAP_SEG;
            float c = (float) Math.cos(a), sn = (float) Math.sin(a);
            float vx = nx * c + dx * sn, vy = ny * c + dy * sn;
            float qx = ex + vx * hw, qy = ey + vy * hw;
            tris.add(new float[]{ex, ey, px0, py0, qx, qy});
            if (s < CAP_SEG) { cx[o] = qx; cy[o++] = qy; }
            px0 = qx;
            py0 = qy;
        }
        return o;
    }

    private static float[] flat(List<float[]> l) {
        int n = 0;
        for (float[] a : l) n += a.length;
        float[] r = new float[n];
        int o = 0;
        for (float[] a : l) { System.arraycopy(a, 0, r, o, a.length); o += a.length; }
        return r;
    }

    private static float segDist2(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float l2 = dx * dx + dy * dy;
        float t = l2 < 1e-12f ? 0f : Math.max(0f, Math.min(1f, ((px - ax) * dx + (py - ay) * dy) / l2));
        float qx = ax + dx * t - px, qy = ay + dy * t - py;
        return qx * qx + qy * qy;
    }
}
