package dev.wraith.render.vector;

import java.util.ArrayList;
import java.util.List;

/**
 * Polygon difference (Greiner-Hormann) and outward offsetting, for cutting one shape out of
 * another: e.g. each lotus petal minus the petals in front of it, widened a touch so a clean gap
 * shows between them. Polygons are flat x, y arrays, simple (not self-crossing), either winding.
 */
public final class Clip {
    private Clip() {}

    private static final class V {
        float x, y, alpha;
        V next, prev, neighbor;
        boolean intersect, entry, visited;

        V(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    /** {@code poly} pushed outwards by {@code d} along its miter normals. */
    public static float[] offset(float[] poly, float d) {
        int n = poly.length / 2;
        float[] x = new float[n], y = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = poly[i * 2];
            y[i] = poly[i * 2 + 1];
        }
        n = Geom.dedupe(x, y, n);
        float[] l = Geom.loop(x, y, n, false);
        float[] out = new float[n * 2];
        for (int i = 0; i < n; i++) {
            out[i * 2] = l[i * 4] + l[i * 4 + 2] * d;
            out[i * 2 + 1] = l[i * 4 + 1] + l[i * 4 + 3] * d;
        }
        return out;
    }

    /** Axis-aligned bounds: minX, minY, maxX, maxY. */
    public static float[] bounds(float[] p) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int i = 0; i + 1 < p.length; i += 2) {
            b[0] = Math.min(b[0], p[i]);
            b[1] = Math.min(b[1], p[i + 1]);
            b[2] = Math.max(b[2], p[i]);
            b[3] = Math.max(b[3], p[i + 1]);
        }
        return b;
    }

    public static boolean overlaps(float[] a, float[] b) {
        return a[0] <= b[2] && b[0] <= a[2] && a[1] <= b[3] && b[1] <= a[3];
    }

    /** a minus b. May be empty, or several pieces. */
    public static List<float[]> difference(float[] a, float[] b) {
        List<float[]> out = new ArrayList<>();
        if (a.length < 6) return out;
        if (b.length < 6 || !overlaps(bounds(a), bounds(b))) {
            out.add(a);
            return out;
        }
        float jitter = 0f;
        for (int attempt = 0; attempt < 4; attempt++) {
            List<float[]> r = tryDifference(a, b, jitter);
            if (r != null) return r;
            jitter = (attempt + 1) * 1.3e-4f * Math.max(1f, extent(b));
        }
        out.add(a); // couldn't do it cleanly: no cut rather than a broken shape
        return out;
    }

    private static float extent(float[] p) {
        float[] bb = bounds(p);
        return Math.max(bb[2] - bb[0], bb[3] - bb[1]);
    }

    private static V list(float[] p, float dx, float dy) {
        V first = null, last = null;
        int n = p.length / 2;
        for (int i = 0; i < n; i++) {
            float x = p[i * 2] + dx, y = p[i * 2 + 1] + dy;
            if (last != null && Math.abs(last.x - x) < 1e-6f && Math.abs(last.y - y) < 1e-6f) continue;
            V v = new V(x, y);
            if (first == null) {
                first = v;
            } else {
                last.next = v;
                v.prev = last;
            }
            last = v;
        }
        if (first == null) return null;
        if (first != last && Math.abs(last.x - first.x) < 1e-6f && Math.abs(last.y - first.y) < 1e-6f) {
            last = last.prev;
        }
        last.next = first;
        first.prev = last;
        return first;
    }

    private static V nextOriginal(V v) {
        V n = v.next;
        while (n.intersect) n = n.next;
        return n;
    }

    /** Links {@code v} between start and end (originals), ordered by alpha among the intersections there. */
    private static void insert(V v, V start, V end) {
        V cur = start;
        while (cur.next != end && cur.next.alpha < v.alpha) cur = cur.next;
        v.next = cur.next;
        v.prev = cur;
        cur.next.prev = v;
        cur.next = v;
    }

    private static boolean inside(float x, float y, V poly) {
        boolean in = false;
        V v = poly;
        do {
            V w = v.next;
            if ((v.y > y) != (w.y > y)) {
                float xi = v.x + (y - v.y) * (w.x - v.x) / (w.y - v.y);
                if (x < xi) in = !in;
            }
            v = w;
        } while (v != poly);
        return in;
    }

    /** @return the pieces, or null when a degenerate touch needs another try with a nudge. */
    private static List<float[]> tryDifference(float[] a, float[] b, float jitter) {
        V sa = list(a, 0f, 0f), sb = list(b, jitter, jitter * 0.7f);
        List<float[]> out = new ArrayList<>();
        if (sa == null || sb == null) return out;

        int count = 0;
        V s = sa;
        do {
            V sn = nextOriginal(s);
            V c = sb;
            do {
                V cn = nextOriginal(c);
                float d = (sn.x - s.x) * (cn.y - c.y) - (sn.y - s.y) * (cn.x - c.x);
                if (Math.abs(d) > 1e-12f) {
                    float ta = ((c.x - s.x) * (cn.y - c.y) - (c.y - s.y) * (cn.x - c.x)) / d;
                    float tb = ((c.x - s.x) * (sn.y - s.y) - (c.y - s.y) * (sn.x - s.x)) / d;
                    float e = 1e-6f;
                    boolean nearA = Math.abs(ta) < e || Math.abs(ta - 1f) < e, nearB = Math.abs(tb) < e || Math.abs(tb - 1f) < e;
                    if (ta > -e && ta < 1f + e && tb > -e && tb < 1f + e && (nearA || nearB)) return null; // touching a vertex
                    if (ta > 0f && ta < 1f && tb > 0f && tb < 1f) {
                        float ix = s.x + (sn.x - s.x) * ta, iy = s.y + (sn.y - s.y) * ta;
                        V i1 = new V(ix, iy), i2 = new V(ix, iy);
                        i1.intersect = i2.intersect = true;
                        i1.alpha = ta;
                        i2.alpha = tb;
                        i1.neighbor = i2;
                        i2.neighbor = i1;
                        insert(i1, s, sn);
                        insert(i2, c, cn);
                        count++;
                    }
                }
                c = cn;
            } while (c != sb);
            s = sn;
        } while (s != sa);

        if (count == 0) {
            if (inside(sa.x, sa.y, sb)) return out;  // a lies inside b: nothing left
            out.add(a);                              // apart (or b inside a, which petals never do)
            return out;
        }
        if ((count & 1) == 1) return null;

        // entry/exit flags: for a minus b, a's flags are inverted
        boolean status = inside(sa.x, sa.y, sb);
        V v = sa;
        do {
            if (v.intersect) {
                v.entry = status;
                status = !status;
            }
            v = v.next;
        } while (v != sa);
        status = !inside(sb.x, sb.y, sa);
        v = sb;
        do {
            if (v.intersect) {
                v.entry = status;
                status = !status;
            }
            v = v.next;
        } while (v != sb);

        // walk the pieces
        int guard = 0;
        V start = sa;
        do {
            if (start.intersect && !start.visited) {
                float[] poly = new float[64];
                int n = 0;
                V cur = start;
                do {
                    cur.visited = true;
                    cur.neighbor.visited = true;
                    if (cur.entry) {
                        do {
                            cur = cur.next;
                            if (n + 2 > poly.length) poly = java.util.Arrays.copyOf(poly, poly.length * 2);
                            poly[n++] = cur.x;
                            poly[n++] = cur.y;
                            if (++guard > 100000) return null;
                        } while (!cur.intersect);
                    } else {
                        do {
                            cur = cur.prev;
                            if (n + 2 > poly.length) poly = java.util.Arrays.copyOf(poly, poly.length * 2);
                            poly[n++] = cur.x;
                            poly[n++] = cur.y;
                            if (++guard > 100000) return null;
                        } while (!cur.intersect);
                    }
                    cur = cur.neighbor;
                } while (!cur.visited);
                if (n >= 6) out.add(java.util.Arrays.copyOf(poly, n));
            }
            start = start.next;
        } while (start != sa);
        return out;
    }
}
