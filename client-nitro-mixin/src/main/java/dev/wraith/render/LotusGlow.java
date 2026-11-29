package dev.wraith.render;

import dev.wraith.model.Model;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * The lotus lit from its edges: petals in the theme's colour, a touch darker than the filled mark and
 * shaded deeper down their middles, a glowing rim running round each one, light pooling up from where
 * the petals meet, hot points at the tips and a soft bloom around the whole flower. Petals are drawn
 * back to front, so a front petal hides the rims behind it. Everything is in the theme's colour, in
 * the model's shade.
 * <p>
 * Used where the mark is shown big: the menu's opening, the model picker and the model intro. The
 * small icon and HUD watermark keep the filled flower (it reads better at a few pixels).
 */
public final class LotusGlow {
    private LotusGlow() {}

    /** The colours for one flower: edge line, the rim inside it, the shaded core, the hot spots. */
    public record Ink(int edge, int rim, int core, int hot, int bloom) {
        /** From a petal colour and a glow colour (a model's shades of the theme). */
        public static Ink of(int petal, int glow) {
            // close to the filled flower: the rim is the petal colour, the core only a little darker
            int edge = ColorUtil.lerp(petal, 0xFFFFFFFF, 0.34f);
            int rim = ColorUtil.lerp(petal, 0xFF000000, 0.04f);
            int core = ColorUtil.lerp(petal, 0xFF05030A, 0.30f);
            int hot = ColorUtil.lerp(glow, 0xFFFFFFFF, 0.55f);
            return new Ink(edge | 0xFF000000, rim | 0xFF000000, core | 0xFF000000, hot | 0xFF000000, glow | 0xFF000000);
        }
    }

    public static Ink ink(Theme t, Model m) {
        return Ink.of(LotusRenderer.petalColor(t, m), LotusRenderer.glowColor(t, m));
    }

    // ------------------------------------------------------------------ the flower

    /**
     * Draws form {@code f} posed by {@code open}/{@code grow} (per layer, 0 bud .. 1 open), petals
     * meeting at (cx, baseY), {@code k} units per lotus unit. {@code burn} (0..1) whitens it (the
     * bloom's flash).
     */
    public static void draw(DrawContext ctx, Lotus.Form f, float cx, float baseY, float k, float[] open, float[] grow,
                            float[] sway, float rot, Ink ink, float burn) {
        petalSeq = 0;
        Render2D.batch(ctx, () -> {
            if (nitro()) heart(ctx, cx, baseY, k, ink);
            // soft bloom behind the whole flower
            Render2D.glowDot(ctx, cx, baseY - k * 0.45f, k * 0.08f, k * 1.05f, ColorUtil.withAlpha(ink.bloom(), 0.16f + 0.25f * burn));
            Render2D.glowDot(ctx, cx, baseY - k * 0.12f, k * 0.04f, k * 0.45f, ColorUtil.withAlpha(ink.hot(), 0.22f + 0.3f * burn));
            for (int layer = 0; layer < f.layers(); layer++) {
                float[] a = f.bud[layer], b = f.open[layer];
                float p = layer < open.length ? open[layer] : 1f, g = layer < grow.length ? grow[layer] : 1f;
                float ang = a[0] + (b[0] - a[0]) * p + (sway == null || layer >= sway.length ? 0f : sway[layer]);
                float len = Math.max(0.02f, a[1] + (b[1] - a[1]) * g);
                float wid = Math.max(0.02f, a[2] + (b[2] - a[2]) * g);
                float bend = a[3] + (b[3] - a[3]) * g;
                float ta = f.baseTaper[layer], tc = f.tipTaper[layer], cu = f.curl[layer] * g;
                boolean vein = !f.pair[layer] && Math.abs(b[0]) < 30f && b[1] > 0.7f;
                petal(ctx, Lotus.petal(cx, baseY, k, ang + rot, len, wid, bend, ta, tc, 0f, cu), k, ink, burn, g);
                if (vein) vein(ctx, Lotus.petal(cx, baseY, k, ang + rot, len * 0.64f, wid * 0.42f, bend, ta, tc, 0f, cu * 0.6f), k, ink, g);
                if (f.pair[layer]) {
                    petal(ctx, Lotus.petal(cx, baseY, k, -ang + rot, len, wid, -bend, ta, tc, 0f, -cu), k, ink, burn, g);
                }
            }
        });
    }

    /** One petal: glow outside, the body lit from its rim and its base, a bright edge, a hot tip. */
    private static void petal(DrawContext ctx, float[] pts, float k, Ink ink, float burn, float g) {
        int m = pts.length / 2, n = m / 2;
        if (n < 2) return;
        // glow ribbons outside the edge
        float gw = Math.max(1.4f, k * 0.075f);
        int gc = ColorUtil.withAlpha(ink.bloom(), 0.20f + 0.3f * burn);
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            soft(ctx, pts[i * 2], pts[i * 2 + 1], pts[j * 2], pts[j * 2 + 1], gw, gc);
        }
        // the body: strips from each edge to the midline, rim-lit, the base glowing
        float lx0 = pts[0], ly0 = pts[1], rx0 = lx0, ry0 = ly0, mx0 = lx0, my0 = ly0;
        int cE0 = edgeCol(ink, 0f, burn), cM0 = midCol(ink, 0f, burn);
        for (int i = 1; i <= n; i++) {
            float lx = pts[i * 2], ly = pts[i * 2 + 1];
            float rx, ry;
            if (i == n) { rx = lx; ry = ly; } else { int r = 2 * n - i; rx = pts[r * 2]; ry = pts[r * 2 + 1]; }
            float mx = (lx + rx) / 2f, my = (ly + ry) / 2f;
            float t = i / (float) n;
            int cE = edgeCol(ink, t, burn), cM = midCol(ink, t, burn);
            Render2D.triangle(ctx, lx0, ly0, cE0, lx, ly, cE, mx, my, cM);
            Render2D.triangle(ctx, lx0, ly0, cE0, mx, my, cM, mx0, my0, cM0);
            Render2D.triangle(ctx, mx0, my0, cM0, mx, my, cM, rx, ry, cE);
            Render2D.triangle(ctx, mx0, my0, cM0, rx, ry, cE, rx0, ry0, cE0);
            lx0 = lx; ly0 = ly; rx0 = rx; ry0 = ry; mx0 = mx; my0 = my; cE0 = cE; cM0 = cM;
        }
        // the edge
        float ew = Math.max(0.55f, k * 0.017f);
        int ec = ColorUtil.lerp(ink.edge(), 0xFFFFFFFF, 0.5f * burn);
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            Render2D.line(ctx, pts[i * 2], pts[i * 2 + 1], pts[j * 2], pts[j * 2 + 1], ew, ec, false);
        }
        // a hot point at the tip
        if (g > 0.3f) Render2D.glowDot(ctx, pts[n * 2], pts[n * 2 + 1], Math.max(0.35f, k * 0.012f), k * 0.075f, ColorUtil.withAlpha(ink.hot(), 0.55f * g));
        if (nitro() && g > 0.5f) energy(ctx, pts, n, m, k, ink, g);
    }

    // ------------------------------------------------------------------ Nitro: light that lives in the flower

    private static int petalSeq;

    private static boolean nitro() {
        var s = dev.wraith.WraithClient.settingsOrNull();
        return s == null || s.nitroFlowers.get();
    }

    private static float now() { return (System.currentTimeMillis() % 1_000_000L) / 1000f; }

    /**
     * Light running up the petal: a bright pulse climbs both edges from the base to the tip, each
     * petal a little after the one before, so the flower ripples outward; the tip twinkles as the
     * pulse arrives.
     */
    private static void energy(DrawContext ctx, float[] pts, int n, int m, float k, Ink ink, float g) {
        int seq = petalSeq++;
        float time = now();
        float period = 2.8f;
        float u = ((time + seq * 0.23f) % period) / period * 1.35f; // 0..1 climbing, then a rest
        if (u <= 1f) {
            float pos = u * n;
            int i0 = Math.min(n - 1, (int) pos);
            float f = pos - i0;
            float w = Math.max(0.7f, k * 0.022f);
            for (int side = 0; side < 2; side++) {
                int a = side == 0 ? i0 : m - i0, b = side == 0 ? i0 + 1 : m - i0 - 1;
                a = ((a % m) + m) % m;
                b = ((b % m) + m) % m;
                float x = pts[a * 2] + (pts[b * 2] - pts[a * 2]) * f, y = pts[a * 2 + 1] + (pts[b * 2 + 1] - pts[a * 2 + 1]) * f;
                float fade = (float) Math.sin(Math.PI * u) * g;
                Render2D.glowDot(ctx, x, y, w * 0.6f, k * 0.09f, ColorUtil.withAlpha(ink.hot(), 0.75f * fade));
                // the trail behind it
                for (int t = 1; t <= 3; t++) {
                    int ta = side == 0 ? i0 - t : m - i0 + t;
                    if (side == 0 && ta < 0) break;
                    if (side == 1 && ta > m) break;
                    ta = ((ta % m) + m) % m;
                    Render2D.glowDot(ctx, pts[ta * 2], pts[ta * 2 + 1], w * 0.35f, k * 0.05f, ColorUtil.withAlpha(ink.edge(), 0.4f * fade * (1f - t / 4f)));
                }
            }
        }
        // the tip twinkles as the pulse lands
        float land = 1f - Math.abs(u - 1f) / 0.18f;
        if (land > 0f) {
            float tx = pts[n * 2], ty = pts[n * 2 + 1], r = k * (0.05f + 0.06f * land);
            Render2D.star(ctx, tx, ty, r, r * 0.18f, 4, 45f * land, ColorUtil.withAlpha(0xFFFFFFFF, 0.85f * land * g));
            Render2D.glowDot(ctx, tx, ty, k * 0.015f, k * 0.12f, ColorUtil.withAlpha(ink.hot(), 0.6f * land * g));
        }
    }

    /** Nitro: the flower's heart beating slowly, a ring of light leaving it on each beat. */
    private static void heart(DrawContext ctx, float cx, float baseY, float k, Ink ink) {
        float time = now();
        float beat = (time % 2.2f) / 2.2f;
        float pulse = (float) Math.exp(-beat * 6f);
        Render2D.glowDot(ctx, cx, baseY - k * 0.16f, k * (0.03f + 0.02f * pulse), k * (0.35f + 0.2f * pulse),
                ColorUtil.withAlpha(ink.hot(), 0.18f + 0.3f * pulse));
        float rr = k * (0.12f + beat * 0.9f);
        Render2D.ring(ctx, cx, baseY - k * 0.16f, rr, Math.max(0.4f, k * 0.012f * (1f - beat)), ColorUtil.withAlpha(ink.bloom(), 0.35f * (1f - beat)));
    }

    /** The nested inner outline of a centre petal. */
    private static void vein(DrawContext ctx, float[] pts, float k, Ink ink, float g) {
        int m = pts.length / 2;
        float w = Math.max(0.45f, k * 0.011f);
        int c = ColorUtil.withAlpha(ink.edge(), 0.7f * g);
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            Render2D.line(ctx, pts[i * 2], pts[i * 2 + 1], pts[j * 2], pts[j * 2 + 1], w, c, false);
        }
    }

    private static int edgeCol(Ink ink, float t, float burn) {
        float base = (1f - t) * (1f - t) * (1f - t);
        int c = ColorUtil.lerp(ink.rim(), ink.hot(), 0.30f * base);
        return ColorUtil.lerp(c, 0xFFFFFFFF, 0.6f * burn);
    }

    private static int midCol(Ink ink, float t, float burn) {
        float base = (float) Math.pow(1f - t, 2.6);
        int c = ColorUtil.lerp(ink.core(), ink.rim(), 0.55f * base);
        return ColorUtil.lerp(c, 0xFFFFFFFF, 0.45f * burn);
    }

    /** A soft ribbon: full colour along the line, clear at both sides. */
    public static void soft(DrawContext ctx, float x1, float y1, float x2, float y2, float width, int color) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-4f) return;
        float nx = -dy / len * width / 2f, ny = dx / len * width / 2f;
        int clear = color & 0x00FFFFFF;
        Render2D.quad4(ctx, x1 + nx, y1 + ny, clear, x2 + nx, y2 + ny, clear, x2, y2, color, x1, y1, color);
        Render2D.quad4(ctx, x1, y1, color, x2, y2, color, x2 - nx, y2 - ny, clear, x1 - nx, y1 - ny, clear);
    }

    // ------------------------------------------------------------------ poses

    /** Model {@code m}'s flower, open and gently swaying. */
    public static void still(DrawContext ctx, Model m, float cx, float baseY, float k, Ink ink, float time, float burn) {
        Lotus.Form f = Lotus.forModel(m);
        int n = f.layers();
        float[] one = new float[n], sway = new float[n];
        java.util.Arrays.fill(one, 1f);
        for (int i = 0; i < n; i++) sway[i] = (float) Math.sin(time * 1.15f + i * 0.9f) * 1.3f;
        draw(ctx, f, cx, baseY, k * (1f + 0.012f * (float) Math.sin(time * 1.7f)), one, one, sway, 0f, ink, burn);
    }

    /**
     * Model {@code m}'s flower blooming: {@code t} on the lotus clock ({@link Lotus#POP} the pod
     * pops, {@link Lotus#BLOOM} the petals burst, {@link Lotus#FLASH} full bloom). Returns the size
     * it's at (0 before the pod).
     */
    public static float bloom(DrawContext ctx, Model m, float cx, float baseY, float k, float t, Ink ink) {
        Lotus.Form keep = Lotus.form();
        Lotus.use(Lotus.forModel(m));
        try {
            Lotus.Form f = Lotus.form();
            float size = Lotus.size(t);
            if (size <= 0.002f) return 0f;
            int n = f.layers();
            float[] open = new float[n], grow = new float[n];
            Lotus.pose(t, open, grow);
            float tremble = t > Lotus.TREMBLE && t < Lotus.BLOOM + 0.05f
                    ? (float) Math.sin((t - Lotus.TREMBLE) * 64f) * 2.4f * (float) Math.sin(Math.PI * Lotus.clamp01((t - Lotus.TREMBLE) / (Lotus.BLOOM + 0.05f - Lotus.TREMBLE))) : 0f;
            float flash = t < Lotus.FLASH ? Lotus.smooth((t - Lotus.FLASH + 0.10f) / 0.10f) * 0.5f : 0.85f * (float) Math.exp(-(t - Lotus.FLASH) * 5f);
            float sway[] = null;
            if (t > Lotus.END) {
                sway = new float[n];
                for (int i = 0; i < n; i++) sway[i] = (float) Math.sin(t * 1.15f + i * 0.9f) * 1.3f * Lotus.clamp01(t - Lotus.END);
            }
            draw(ctx, f, cx, baseY, k * size * Lotus.breathe(t), open, grow, sway, tremble, ink, flash);
            return size;
        } finally {
            Lotus.use(keep);
        }
    }
}
