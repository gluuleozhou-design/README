package harness;

import org.joml.Matrix4f;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayDeque;

/**
 * A tiny software GPU for Wraith's GUI: quads of coloured vertices (Gouraud, src-alpha blending,
 * pixel-centre sampling like GL) and text through AWT, both clipped by the scissor stack.
 */
public final class Raster {
    public static boolean capture;
    public static BufferedImage img;
    private static int[] px;
    private static int W, H_;
    private static final float[] QX = new float[4], QY = new float[4];
    private static final int[] QC = new int[4];
    private static int qn;
    private static float pendX, pendY;
    private static boolean pending;
    private static final ArrayDeque<int[]> SCISSOR = new ArrayDeque<>();
    private static int[] clip;

    public static void begin(int w, int h, int bg) {
        W = w; H_ = h;
        img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        px = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        java.util.Arrays.fill(px, bg);
        SCISSOR.clear();
        clip = new int[]{0, 0, w, h};
        qn = 0; pending = false;
    }

    /** Draw an image (e.g. a world backdrop) into the frame. */
    public static void backdrop(BufferedImage b) {
        if (!capture) return;
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(b, 0, 0, W, H_, null);
        g.dispose();
    }

    public static void pushScissor(int x1, int y1, int x2, int y2) {
        Matrix4f m = H.top();
        double s = H.scale;
        int a = (int) Math.floor((m.m00 * x1 + m.m30) * s), b = (int) Math.floor((m.m11 * y1 + m.m31) * s);
        int c = (int) Math.ceil((m.m00 * x2 + m.m30) * s), d = (int) Math.ceil((m.m11 * y2 + m.m31) * s);
        int[] parent = SCISSOR.isEmpty() ? new int[]{0, 0, W, H_} : SCISSOR.peek();
        int[] r = {Math.max(parent[0], a), Math.max(parent[1], b), Math.min(parent[2], c), Math.min(parent[3], d)};
        SCISSOR.push(r);
        clip = r;
    }

    public static void popScissor() {
        if (!SCISSOR.isEmpty()) SCISSOR.pop();
        clip = SCISSOR.isEmpty() ? new int[]{0, 0, W, H_} : SCISSOR.peek();
    }

    public static void vertex(Object mat, float x, float y, float z) {
        if (!capture) return;
        Matrix4f m = mat instanceof Matrix4f mm ? mm : H.top();
        float tx = m.m00 * x + m.m10 * y + m.m30, ty = m.m01 * x + m.m11 * y + m.m31;
        pendX = (float) (tx * H.scale); pendY = (float) (ty * H.scale);
        pending = true;
    }

    public static void color(int c) {
        if (!capture || !pending) return;
        pending = false;
        QX[qn] = pendX; QY[qn] = pendY; QC[qn] = c;
        if (++qn == 4) {
            qn = 0;
            tri(0, 1, 2);
            tri(0, 2, 3);
        }
    }

    /** Edge function, computed in a canonical order so a shared edge gives exactly opposite values in its two triangles. */
    private static float edge(float ax, float ay, float bx, float by, float px, float py) {
        if (ax > bx || (ax == bx && ay > by)) return -((ax - bx) * (py - by) - (ay - by) * (px - bx));
        return (bx - ax) * (py - ay) - (by - ay) * (px - ax);
    }

    /** Top-left style tie rule: of the two triangles sharing an edge, exactly one owns pixels on it. */
    private static boolean owns(float ax, float ay, float bx, float by) {
        float dy = by - ay, dx = bx - ax;
        return dy > 0 || (dy == 0 && dx > 0);
    }

    private static void tri(int i0, int i1, int i2) {
        float x0 = QX[i0], y0 = QY[i0], x1 = QX[i1], y1 = QY[i1], x2 = QX[i2], y2 = QY[i2];
        int c0 = QC[i0], c1 = QC[i1], c2 = QC[i2];
        float area = edge(x0, y0, x1, y1, x2, y2);
        if (Math.abs(area) < 1e-6f) return;
        if (area < 0) { // make it counter-clockwise (positive) so inside is e >= 0 on all three edges
            float tx = x1, ty = y1; x1 = x2; y1 = y2; x2 = tx; y2 = ty;
            int tc = c1; c1 = c2; c2 = tc;
            area = -area;
        }
        int minX = Math.max(clip[0], (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(clip[2] - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(clip[1], (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(clip[3] - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        if (minX > maxX || minY > maxY) return;
        boolean o0 = owns(x1, y1, x2, y2), o1 = owns(x2, y2, x0, y0), o2 = owns(x0, y0, x1, y1);
        float a0 = (c0 >>> 24) / 255f, r0 = (c0 >> 16 & 255), g0 = (c0 >> 8 & 255), b0 = (c0 & 255);
        float a1 = (c1 >>> 24) / 255f, r1 = (c1 >> 16 & 255), g1 = (c1 >> 8 & 255), b1 = (c1 & 255);
        float a2 = (c2 >>> 24) / 255f, r2 = (c2 >> 16 & 255), g2 = (c2 >> 8 & 255), b2 = (c2 & 255);
        float inv = 1f / area;
        for (int py = minY; py <= maxY; py++) {
            float cy = py + 0.5f;
            for (int pxx = minX; pxx <= maxX; pxx++) {
                float cx = pxx + 0.5f;
                float e0 = edge(x1, y1, x2, y2, cx, cy), e1 = edge(x2, y2, x0, y0, cx, cy), e2 = edge(x0, y0, x1, y1, cx, cy);
                if (e0 < 0 || e1 < 0 || e2 < 0) continue;
                if ((e0 == 0 && !o0) || (e1 == 0 && !o1) || (e2 == 0 && !o2)) continue;
                float w0 = e0 * inv, w1 = e1 * inv, w2 = e2 * inv;
                float a = a0 * w0 + a1 * w1 + a2 * w2;
                if (a <= 0.0005f) continue;
                if (a > 1f) a = 1f;
                float r = r0 * w0 + r1 * w1 + r2 * w2, g = g0 * w0 + g1 * w1 + g2 * w2, b = b0 * w0 + b1 * w1 + b2 * w2;
                int i = py * W + pxx, d = px[i];
                int nr = (int) (r * a + (d >> 16 & 255) * (1 - a) + 0.5f);
                int ng = (int) (g * a + (d >> 8 & 255) * (1 - a) + 0.5f);
                int nb = (int) (b * a + (d & 255) * (1 - a) + 0.5f);
                px[i] = (Math.min(255, nr) << 16) | (Math.min(255, ng) << 8) | Math.min(255, nb);
            }
        }
    }

    /** Text at (x, y) in the current matrix: the line box's top at y, like Minecraft. */
    public static int text(net.minecraft.text.Text t, int x, int y, int color) {
        float w = Fonts.width(t);
        if (!capture || t == null) return Math.round(w);
        Fonts.Face f = Fonts.face(t.getStyle() == null ? null : t.getStyle().getFont());
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setClip(clip[0], clip[1], clip[2] - clip[0], clip[3] - clip[1]);
        Matrix4f m = H.top();
        AffineTransform at = new AffineTransform(m.m00, m.m01, m.m10, m.m11, m.m30, m.m31);
        AffineTransform s = AffineTransform.getScaleInstance(H.scale, H.scale);
        s.concatenate(at);
        g.setTransform(s);
        int a = color >>> 24;
        if (a < 4) a = 255;
        g.setColor(new Color((color >> 16) & 255, (color >> 8) & 255, color & 255, a));
        g.setFont(f.font);
        g.drawString(t.getString(), x + f.shiftX, y + f.baseline);
        g.dispose();
        return Math.round(w);
    }
}
