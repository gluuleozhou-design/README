package dev.wraith.render.vector;

/** Polygon helpers: clean-up, ear-clipping triangulation, half-plane clipping and miter normals. */
public final class Geom {
    private Geom() {}

    /** Drops consecutive duplicate points (and a closing duplicate) in place. @return the new count */
    static int dedupe(float[] x, float[] y, int n) {
        if (n == 0) return 0;
        int m = 1;
        for (int i = 1; i < n; i++) {
            if (Math.abs(x[i] - x[m - 1]) > 1e-5f || Math.abs(y[i] - y[m - 1]) > 1e-5f) {
                x[m] = x[i];
                y[m] = y[i];
                m++;
            }
        }
        while (m > 1 && Math.abs(x[m - 1] - x[0]) <= 1e-5f && Math.abs(y[m - 1] - y[0]) <= 1e-5f) m--;
        return m;
    }

    /** Twice the signed area (positive = counter-clockwise in maths axes, clockwise on screen). */
    static float area2(float[] x, float[] y, int n) {
        double a = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            a += (double) x[i] * y[j] - (double) x[j] * y[i];
        }
        return (float) a;
    }

    private static float cross(float ax, float ay, float bx, float by, float px, float py) {
        return (bx - ax) * (py - ay) - (by - ay) * (px - ax);
    }

    /** Triangulates a simple polygon (either winding) by ear clipping. @return x, y per vertex, 3 per triangle */
    static float[] triangulate(float[] x, float[] y, int n) {
        if (n < 3) return new float[0];
        float s = area2(x, y, n) >= 0f ? 1f : -1f;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            minX = Math.min(minX, x[i]); maxX = Math.max(maxX, x[i]);
            minY = Math.min(minY, y[i]); maxY = Math.max(maxY, y[i]);
        }
        float ext = Math.max(maxX - minX, maxY - minY);
        float eps = ext * ext * 1e-9f;
        int[] idx = new int[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        int m = n;
        float[] out = new float[(n - 2) * 6];
        int o = 0;
        int i = 0, misses = 0, guard = 0;
        while (m > 3 && guard++ < n * n * 8) {
            int pos = i % m;
            int ia = idx[(pos + m - 1) % m], ib = idx[pos], ic = idx[(pos + 1) % m];
            float cr = cross(x[ia], y[ia], x[ib], y[ib], x[ic], y[ic]) * s;
            boolean ear = false;
            if (cr > eps) {
                ear = true;
                for (int j = 0; j < m; j++) {
                    int p = idx[j];
                    if (p == ia || p == ib || p == ic || same(x, y, p, ia) || same(x, y, p, ib) || same(x, y, p, ic)) continue;
                    if (cross(x[ia], y[ia], x[ib], y[ib], x[p], y[p]) * s >= -eps
                            && cross(x[ib], y[ib], x[ic], y[ic], x[p], y[p]) * s >= -eps
                            && cross(x[ic], y[ic], x[ia], y[ia], x[p], y[p]) * s >= -eps) {
                        ear = false;
                        break;
                    }
                }
            }
            if (ear) {
                if (o + 6 > out.length) out = java.util.Arrays.copyOf(out, out.length * 2 + 6);
                out[o++] = x[ia]; out[o++] = y[ia];
                out[o++] = x[ib]; out[o++] = y[ib];
                out[o++] = x[ic]; out[o++] = y[ic];
                System.arraycopy(idx, pos + 1, idx, pos, m - pos - 1);
                m--;
                i = pos;
                misses = 0;
                continue;
            }
            i++;
            if (++misses > m) {
                // a full lap without an ear: drop the flattest vertex (collinear or a spike from clipping)
                int best = 0;
                float bestAbs = Float.MAX_VALUE;
                for (int j = 0; j < m; j++) {
                    int a = idx[(j + m - 1) % m], b = idx[j], c = idx[(j + 1) % m];
                    float v = Math.abs(cross(x[a], y[a], x[b], y[b], x[c], y[c]));
                    if (v < bestAbs) {
                        bestAbs = v;
                        best = j;
                    }
                }
                System.arraycopy(idx, best + 1, idx, best, m - best - 1);
                m--;
                misses = 0;
            }
        }
        if (m == 3) {
            int a = idx[0], b = idx[1], c = idx[2];
            if (Math.abs(cross(x[a], y[a], x[b], y[b], x[c], y[c])) > eps) {
                if (o + 6 > out.length) out = java.util.Arrays.copyOf(out, out.length + 6);
                out[o++] = x[a]; out[o++] = y[a];
                out[o++] = x[b]; out[o++] = y[b];
                out[o++] = x[c]; out[o++] = y[c];
            }
        }
        return o == out.length ? out : java.util.Arrays.copyOf(out, o);
    }

    private static boolean same(float[] x, float[] y, int a, int b) {
        return Math.abs(x[a] - x[b]) <= 1e-5f && Math.abs(y[a] - y[b]) <= 1e-5f;
    }

    /**
     * The feather loop of a polygon: each point with its outward miter direction, scaled so
     * moving one unit along it moves one unit away from both neighbouring edges (capped at
     * sharp tips). {@code inward} flips it (for the inside edge of a ring).
     */
    static float[] loop(float[] x, float[] y, int n, boolean inward) {
        float s = area2(x, y, n) >= 0f ? 1f : -1f;
        if (inward) s = -s;
        float[] out = new float[n * 4];
        for (int i = 0; i < n; i++) {
            int p = (i + n - 1) % n, q = (i + 1) % n;
            float e0x = x[i] - x[p], e0y = y[i] - y[p], e1x = x[q] - x[i], e1y = y[q] - y[i];
            float l0 = (float) Math.sqrt(e0x * e0x + e0y * e0y), l1 = (float) Math.sqrt(e1x * e1x + e1y * e1y);
            if (l0 < 1e-6f) l0 = 1e-6f;
            if (l1 < 1e-6f) l1 = 1e-6f;
            e0x /= l0; e0y /= l0; e1x /= l1; e1y /= l1;
            float n0x = s * e0y, n0y = -s * e0x, n1x = s * e1y, n1y = -s * e1x;
            float mx = n0x + n1x, my = n0y + n1y;
            float ml = (float) Math.sqrt(mx * mx + my * my);
            if (ml < 1e-4f) {
                mx = n0x;
                my = n0y;
            } else {
                mx /= ml;
                my /= ml;
            }
            float dot = mx * n0x + my * n0y;
            float scale = 1f / Math.max(dot, 0.45f);
            out[i * 4] = x[i];
            out[i * 4 + 1] = y[i];
            out[i * 4 + 2] = mx * scale;
            out[i * 4 + 3] = my * scale;
        }
        return out;
    }

    /**
     * Clips a polygon to one side of the line a-b (right = the side on your right walking from a
     * to b, on screen). @return the number of points written to ox/oy (sized n * 2 + 2)
     */
    public static int clip(float[] x, float[] y, int n, float ax, float ay, float bx, float by, boolean right, float[] ox, float[] oy) {
        int o = 0;
        for (int i = 0; i < n; i++) {
            int p = (i + n - 1) % n;
            float sp = cross(ax, ay, bx, by, x[p], y[p]), si = cross(ax, ay, bx, by, x[i], y[i]);
            if (!right) {
                sp = -sp;
                si = -si;
            }
            boolean inP = sp >= 0f, inI = si >= 0f;
            if (inI) {
                if (!inP) {
                    float t = sp / (sp - si);
                    ox[o] = x[p] + (x[i] - x[p]) * t;
                    oy[o++] = y[p] + (y[i] - y[p]) * t;
                }
                ox[o] = x[i];
                oy[o++] = y[i];
            } else if (inP) {
                float t = sp / (sp - si);
                ox[o] = x[p] + (x[i] - x[p]) * t;
                oy[o++] = y[p] + (y[i] - y[p]) * t;
            }
        }
        return o;
    }
}
