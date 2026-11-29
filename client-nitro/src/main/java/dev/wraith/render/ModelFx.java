package dev.wraith.render;

import dev.wraith.model.Model;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Each model's own effects, all in the theme's colour in the model's shade:
 * <ul>
 *   <li><b>Nexus</b>: calm light, rays and motes.</li>
 *   <li><b>Sentinel</b>: hexagonal shields that assemble, pulse and shimmer.</li>
 *   <li><b>Revenant</b>: blades and slashes.</li>
 *   <li><b>Oblivion</b>: lightning: charging into the seed, bursting out at full bloom, crackling
 *   round the flower and crawling along the menu's edges.</li>
 * </ul>
 * Used by the model intro (menu opening), the model picker and the menu's ambient layer.
 */
public final class ModelFx {
    private ModelFx() {}

    // ------------------------------------------------------------------ randomness that holds still for a frame

    private static float hash(long a, long b) {
        long h = a * 0x9E3779B97F4A7C15L ^ (b + 0x632BE59BD9B4E019L) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 31;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 29;
        return (h >>> 40) / (float) (1L << 24);
    }

    // ------------------------------------------------------------------ lightning

    private static final float[] BX = new float[129], BY = new float[129];

    /**
     * A bolt from (x0, y0) to (x1, y1): midpoint displacement (seeded, so it holds its shape until
     * the seed changes), with {@code forks} branches. A wide soft glow, a coloured body and a white
     * core.
     */
    public static void bolt(DrawContext ctx, float x0, float y0, float x1, float y1, long seed, float jag, float width,
                            int color, float alpha, int forks) {
        if (alpha <= 0.01f) return;
        int n = build(x0, y0, x1, y1, seed, jag, 5);
        float[] xs = java.util.Arrays.copyOf(BX, n), ys = java.util.Arrays.copyOf(BY, n);
        draw(ctx, xs, ys, n, width, color, alpha);
        for (int f = 0; f < forks; f++) {
            int at = 2 + (int) (hash(seed, 40 + f) * (n - 5));
            float dx = x1 - x0, dy = y1 - y0;
            float rem = (float) Math.sqrt(dx * dx + dy * dy) * (1f - at / (float) n) * (0.35f + 0.3f * hash(seed, 50 + f));
            double ang = Math.atan2(dy, dx) + (hash(seed, 60 + f) < 0.5f ? -1 : 1) * (0.45 + 0.5 * hash(seed, 70 + f));
            float ex = xs[at] + (float) Math.cos(ang) * rem, ey = ys[at] + (float) Math.sin(ang) * rem;
            int m = build(xs[at], ys[at], ex, ey, seed * 31 + f, jag * 1.1f, 4);
            draw(ctx, BX, BY, m, width * 0.55f, color, alpha * 0.8f);
        }
    }

    private static int build(float x0, float y0, float x1, float y1, long seed, float jag, int depth) {
        int n = (1 << depth) + 1;
        BX[0] = x0; BY[0] = y0; BX[n - 1] = x1; BY[n - 1] = y1;
        float len = (float) Math.hypot(x1 - x0, y1 - y0);
        float nx = -(y1 - y0) / Math.max(1e-4f, len), ny = (x1 - x0) / Math.max(1e-4f, len);
        int step = n - 1;
        float amp = jag * len;
        int k = 0;
        while (step > 1) {
            int half = step / 2;
            for (int i = half; i < n; i += step) {
                float d = (hash(seed, k++) - 0.5f) * amp;
                BX[i] = (BX[i - half] + BX[i + half]) / 2f + nx * d;
                BY[i] = (BY[i - half] + BY[i + half]) / 2f + ny * d;
            }
            step = half;
            amp *= 0.55f;
        }
        return n;
    }

    private static void draw(DrawContext ctx, float[] xs, float[] ys, int n, float width, int color, float alpha) {
        int sat = ColorUtil.saturate(color, 1.25f);
        int glow = ColorUtil.withAlpha(sat, 0.34f * alpha), halo = ColorUtil.withAlpha(sat, 0.12f * alpha),
                body = ColorUtil.withAlpha(ColorUtil.lerp(sat, 0xFFFFFFFF, 0.12f), 0.9f * alpha),
                core = ColorUtil.withAlpha(ColorUtil.lerp(sat, 0xFFFFFFFF, 0.8f), 0.9f * alpha);
        for (int i = 0; i + 1 < n; i++) LotusGlow.soft(ctx, xs[i], ys[i], xs[i + 1], ys[i + 1], width * 14f, halo);
        for (int i = 0; i + 1 < n; i++) LotusGlow.soft(ctx, xs[i], ys[i], xs[i + 1], ys[i + 1], width * 5f, glow);
        for (int i = 0; i + 1 < n; i++) Render2D.line(ctx, xs[i], ys[i], xs[i + 1], ys[i + 1], width * 1.5f, body, true);
        for (int i = 0; i + 1 < n; i++) Render2D.line(ctx, xs[i], ys[i], xs[i + 1], ys[i + 1], width * 0.5f, core, false);
    }

    // ------------------------------------------------------------------ shapes

    private static void hex(DrawContext ctx, float cx, float cy, float r, float rot, float width, int line, int fill) {
        float[] x = new float[6], y = new float[6];
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(rot + 60 * i + 30);
            x[i] = cx + (float) Math.cos(a) * r;
            y[i] = cy + (float) Math.sin(a) * r;
        }
        if (ColorUtil.alpha(fill) > 0) for (int i = 0; i < 6; i++) Render2D.triangle(ctx, cx, cy, x[i], y[i], x[(i + 1) % 6], y[(i + 1) % 6], fill);
        for (int i = 0; i < 6; i++) Render2D.line(ctx, x[i], y[i], x[(i + 1) % 6], y[(i + 1) % 6], width, line, true);
    }

    /** A blade: a thin, sharp crescent along (dx, dy). */
    private static void blade(DrawContext ctx, float cx, float cy, float len, float wid, float angDeg, int color, int edge) {
        float[] p = Lotus.petal(cx, cy, 1f, angDeg, len, wid, 0.18f, 0.5f, 2.2f);
        int m = p.length / 2;
        for (int i = 1; i + 1 < m; i++) Render2D.triangle(ctx, p[0], p[1], p[i * 2], p[i * 2 + 1], p[i * 2 + 2], p[i * 2 + 3], color);
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            Render2D.line(ctx, p[i * 2], p[i * 2 + 1], p[j * 2], p[j * 2 + 1], 0.5f, edge, false);
        }
    }

    /** A slash: a bright tapered streak from a to b, revealed by {@code p} (0..1) and fading by {@code fade}. */
    private static void slash(DrawContext ctx, float ax, float ay, float bx, float by, float width, float p, float fade, int color) {
        if (fade <= 0.01f || p <= 0f) return;
        float ex = ax + (bx - ax) * p, ey = ay + (by - ay) * p;
        float dx = ex - ax, dy = ey - ay, len = (float) Math.hypot(dx, dy);
        if (len < 0.01f) return;
        float nx = -dy / len, ny = dx / len;
        int c = ColorUtil.withAlpha(ColorUtil.lerp(color, 0xFFFFFFFF, 0.5f), fade), clear = c & 0x00FFFFFF;
        float mx = ax + dx * 0.7f, my = ay + dy * 0.7f, w = width * fade;
        Render2D.quad4(ctx, ax, ay, clear, mx + nx * w, my + ny * w, c, ex, ey, c, mx - nx * w, my - ny * w, c);
        LotusGlow.soft(ctx, ax, ay, ex, ey, width * 7f, ColorUtil.withAlpha(color, 0.3f * fade));
        Render2D.glowDot(ctx, ex, ey, width * 0.8f, width * 6f, ColorUtil.withAlpha(0xFFFFFFFF, 0.7f * fade));
    }

    private static void shock(DrawContext ctx, float cx, float cy, float r, float thick, int color, float a) {
        if (a <= 0.01f || r <= 0f) return;
        Render2D.ring(ctx, cx, cy, r, thick, ColorUtil.withAlpha(color, a));
        Render2D.ring(ctx, cx, cy, r + thick * 1.5f, thick * 3f, ColorUtil.withAlpha(color, a * 0.25f));
    }

    private static float sm(float v) { v = Math.max(0f, Math.min(1f, v)); return v * v * (3f - 2f * v); }

    // ------------------------------------------------------------------ auras (picker, after the intro)

    /** The model's aura around a flower whose petals meet at (cx, cy), {@code k} units per lotus unit. */
    public static void aura(DrawContext ctx, Model m, float cx, float cy, float k, float time, LotusGlow.Ink ink, float amount) {
        if (amount <= 0.01f) return;
        float oy = cy - k * 0.5f; // the flower's middle
        Render2D.batch(ctx, () -> {
            switch (m) {
                case NEXUS -> {
                    for (int i = 0; i < 7; i++) {
                        double a = time * 0.6 + i * Math.PI * 2 / 7;
                        float x = cx + (float) Math.cos(a) * k * 1.35f, y = oy + (float) Math.sin(a) * k * 0.62f;
                        float tw = 0.5f + 0.5f * (float) Math.sin(time * 2.3f + i);
                        Render2D.glowDot(ctx, x, y, k * 0.022f, k * 0.12f, ColorUtil.withAlpha(ink.hot(), (0.35f + 0.4f * tw) * amount));
                    }
                }
                case SENTINEL -> {
                    float rot = time * 9f;
                    hex(ctx, cx, oy, k * 1.42f, rot, Math.max(0.5f, k * 0.012f), ColorUtil.withAlpha(ink.edge(), 0.35f * amount), 0);
                    hex(ctx, cx, oy, k * 1.5f, -rot * 0.6f, Math.max(0.4f, k * 0.007f), ColorUtil.withAlpha(ink.edge(), 0.16f * amount), 0);
                    for (int i = 0; i < 12; i++) {
                        double a = Math.toRadians(i * 30 + rot * 0.5);
                        float x = cx + (float) Math.cos(a) * k * 1.18f, y = oy + (float) Math.sin(a) * k * 1.18f;
                        float wave = 0.5f + 0.5f * (float) Math.sin(time * 2.6f - i * 0.52f);
                        hex(ctx, x, y, k * 0.13f, rot, Math.max(0.4f, k * 0.008f), ColorUtil.withAlpha(ink.edge(), (0.15f + 0.45f * wave) * amount),
                                ColorUtil.withAlpha(ink.bloom(), 0.06f * wave * amount));
                    }
                }
                case REVENANT -> {
                    for (int i = 0; i < 3; i++) {
                        float a0 = time * 1.9f + i * 2.094f;
                        for (int tr = 4; tr >= 0; tr--) {
                            float a = a0 - tr * 0.09f;
                            float x = cx + (float) Math.cos(a) * k * 1.3f, y = oy + (float) Math.sin(a) * k * 0.95f;
                            float fade = (1f - tr / 5f) * amount;
                            blade(ctx, x, y, k * 0.34f, k * 0.07f, (float) Math.toDegrees(a) + 180f,
                                    ColorUtil.withAlpha(tr == 0 ? ink.edge() : ink.bloom(), (tr == 0 ? 0.85f : 0.18f) * fade),
                                    ColorUtil.withAlpha(ink.hot(), (tr == 0 ? 0.9f : 0f) * fade));
                        }
                    }
                    float ph = (time % 2.6f) / 0.35f;
                    if (ph < 1.6f) {
                        float p = Math.min(1f, ph), fade = 1f - sm((ph - 0.9f) / 0.7f);
                        slash(ctx, cx - k * 1.1f, oy - k * 0.7f, cx + k * 1.1f, oy + k * 0.6f, k * 0.035f, p, fade * amount, ink.bloom());
                        slash(ctx, cx + k * 1.1f, oy - k * 0.7f, cx - k * 1.1f, oy + k * 0.6f, k * 0.035f, Math.max(0f, p - 0.25f) / 0.75f, fade * amount, ink.bloom());
                    }
                }
                case OBLIVION -> {
                    // quick flashes all the way round the flower, never in the same place twice
                    for (int c = 0; c < 4; c++) {
                        float slotT = time / 0.11f + c * 0.27f;
                        long j = (long) slotT;
                        float u = slotT - j;
                        if (hash(j, 300 + c) > 0.5f) continue;
                        double a = Math.toRadians(hash(j, 310 + c) * 360f);
                        float r0 = k * (0.35f + 0.15f * hash(j, 320 + c)), r1 = k * (1.05f + 0.9f * hash(j, 330 + c));
                        float x0 = cx + (float) Math.cos(a) * r0, y0 = oy + (float) Math.sin(a) * r0 * 0.85f;
                        float x1 = cx + (float) Math.cos(a) * r1, y1 = oy + (float) Math.sin(a) * r1 * 0.85f;
                        float fl = (1f - u * 0.6f) * (0.45f + 0.55f * hash(j, 340 + c));
                        bolt(ctx, x0, y0, x1, y1, j * 7 + c * 131 + (long) (u * 3f), 0.3f, Math.max(0.4f, k * 0.011f), ink.bloom(), fl * amount, hash(j, 350 + c) < 0.4f ? 1 : 0);
                    }
                    { // now and then a bigger strike reaching well out
                        float slotT = time / 0.7f;
                        long j = (long) slotT;
                        float u = (slotT - j) * 0.7f;
                        if (hash(j, 360) < 0.45f && u < 0.2f) {
                            long f = (long) (u * 40f);
                            if (f == 0 || hash(j * 31 + f, 361) > 0.3f) {
                                double a = Math.toRadians(hash(j, 362) * 360f);
                                float r1 = k * (2.0f + 0.8f * hash(j, 363));
                                bolt(ctx, cx + (float) Math.cos(a) * k * 0.4f, oy + (float) Math.sin(a) * k * 0.34f, cx + (float) Math.cos(a) * r1,
                                        oy + (float) Math.sin(a) * r1 * 0.8f, j * 13 + f / 2, 0.28f, Math.max(0.55f, k * 0.016f), ink.bloom(),
                                        amount * (1f - u / 0.2f), 2);
                            }
                        }
                    }
                    for (int i = 0; i < 10; i++) { // embers rising
                        float life = ((time * 0.45f + hash(i, 5)) % 1f);
                        float x = cx + (hash(i, 6) - 0.5f) * k * 2.4f + (float) Math.sin(time * 2 + i) * k * 0.05f, y = oy + k * 0.6f - life * k * 1.6f;
                        Render2D.glowDot(ctx, x, y, k * 0.012f, k * 0.06f, ColorUtil.withAlpha(ink.hot(), 0.7f * (1f - life) * amount));
                    }
                }
            }
            var st = dev.wraith.WraithClient.settingsOrNull();
            if (st == null || st.nitroFlowers.get()) nitroAura(ctx, m, cx, oy, k, time, ink, amount);
        });
    }

    // ------------------------------------------------------------------ Nitro: each model's signature, louder

    /** A comet: a bright head and a fading tail along an ellipse (rx, ry) tilted by {@code tilt}. */
    private static void comet(DrawContext ctx, float cx, float cy, float rx, float ry, float tilt, float ang, float k, int head, int tail, float a) {
        double ct = Math.cos(tilt), stl = Math.sin(tilt);
        for (int t = 9; t >= 0; t--) {
            double q = ang - t * 0.07;
            float ex = (float) Math.cos(q) * rx, ey = (float) Math.sin(q) * ry;
            float x = cx + (float) (ex * ct - ey * stl), y = cy + (float) (ex * stl + ey * ct);
            float f = 1f - t / 10f;
            if (t == 0) Render2D.glowDot(ctx, x, y, k * 0.03f, k * 0.16f, ColorUtil.withAlpha(head, a));
            else Render2D.glowDot(ctx, x, y, k * 0.014f * f, k * 0.06f * f, ColorUtil.withAlpha(tail, 0.55f * f * a));
        }
    }

    /** A faint ellipse (rx, ry) tilted by {@code tilt}: a ring of short soft strokes. */
    private static void orbit(DrawContext ctx, float cx, float cy, float rx, float ry, float tilt, float w, int color) {
        double ct = Math.cos(tilt), stl = Math.sin(tilt);
        float px = 0, py = 0;
        for (int i = 0; i <= 48; i++) {
            double q = i * Math.PI * 2 / 48;
            float ex = (float) Math.cos(q) * rx, ey = (float) Math.sin(q) * ry;
            float x = cx + (float) (ex * ct - ey * stl), y = cy + (float) (ex * stl + ey * ct);
            if (i > 0) LotusGlow.soft(ctx, px, py, x, y, w, color);
            px = x;
            py = y;
        }
    }

    private static void nitroAura(DrawContext ctx, Model m, float cx, float oy, float k, float time, LotusGlow.Ink ink, float amount) {
        switch (m) {
            case NEXUS -> {
                // two tilted orbits, a comet on each, and the motes leave trails
                orbit(ctx, cx, oy, k * 1.55f, k * 0.42f, 0.35f, k * 0.03f, ColorUtil.withAlpha(ink.bloom(), 0.18f * amount));
                orbit(ctx, cx, oy, k * 1.4f, k * 0.36f, -0.42f, k * 0.03f, ColorUtil.withAlpha(ink.bloom(), 0.14f * amount));
                comet(ctx, cx, oy, k * 1.55f, k * 0.42f, 0.35f, time * 1.3f, k, ink.hot(), ink.edge(), amount);
                comet(ctx, cx, oy, k * 1.4f, k * 0.36f, -0.42f, -time * 1.05f + 2f, k, ink.hot(), ink.edge(), amount * 0.85f);
                float beat = (time % 3f) / 3f;
                Render2D.ring(ctx, cx, oy, k * (0.6f + beat * 1.3f), Math.max(0.4f, k * 0.014f * (1f - beat)), ColorUtil.withAlpha(ink.edge(), 0.3f * (1f - beat) * amount));
            }
            case SENTINEL -> {
                // a scan line sweeping the shield, and cells flashing as it passes
                float r = k * 1.42f;
                float sweep = ((time % 2.4f) / 2.4f) * 2f - 1f; // -1 .. 1 across, top to bottom
                float sy = oy + sweep * r * 0.86f;
                float half = (float) Math.sqrt(Math.max(0f, 1f - sweep * sweep)) * r * 0.86f;
                if (half > 1f) {
                    LotusGlow.soft(ctx, cx - half, sy, cx + half, sy, k * 0.1f, ColorUtil.withAlpha(ink.bloom(), 0.22f * amount));
                    Render2D.line(ctx, cx - half, sy, cx + half, sy, Math.max(0.4f, k * 0.01f), ColorUtil.withAlpha(ink.edge(), 0.55f * amount), true);
                }
                for (int i = 0; i < 12; i++) {
                    double a = Math.toRadians(i * 30 + time * 4.5);
                    float x = cx + (float) Math.cos(a) * k * 1.18f, y = oy + (float) Math.sin(a) * k * 1.18f;
                    float near = 1f - Math.min(1f, Math.abs(y - sy) / (k * 0.25f));
                    if (near > 0f) hex(ctx, x, y, k * 0.14f, time * 9f, Math.max(0.5f, k * 0.012f), ColorUtil.withAlpha(0xFFFFFFFF, 0.7f * near * amount),
                            ColorUtil.withAlpha(ink.bloom(), 0.25f * near * amount));
                }
            }
            case REVENANT -> {
                // sparks thrown off the blades' tips, and a slow crescent turning against them
                for (int i = 0; i < 3; i++) {
                    float a0 = time * 1.9f + i * 2.094f;
                    float tx = cx + (float) Math.cos(a0) * k * 1.3f, ty = oy + (float) Math.sin(a0) * k * 0.95f;
                    for (int s2 = 0; s2 < 4; s2++) {
                        float life = ((time * 2.2f + s2 * 0.25f + i * 0.13f) % 1f);
                        double out = a0 + 1.2 + hash(s2 + i * 7 + (long) (time * 2.2f), 41) * 0.8;
                        float x = tx + (float) Math.cos(out) * life * k * 0.45f, y = ty + (float) Math.sin(out) * life * k * 0.45f + life * life * k * 0.2f;
                        Render2D.glowDot(ctx, x, y, k * 0.01f, k * 0.05f, ColorUtil.withAlpha(ink.hot(), 0.8f * (1f - life) * amount));
                    }
                }
                for (int c = 0; c < 2; c++) {
                    float st = -time * 0.8f + c * (float) Math.PI;
                    for (int j = 0; j < 14; j++) {
                        float a1 = st + j * 0.09f, a2 = a1 + 0.09f;
                        float f = (float) Math.sin(Math.PI * j / 14f);
                        LotusGlow.soft(ctx, cx + (float) Math.cos(a1) * k * 1.7f, oy + (float) Math.sin(a1) * k * 1.2f,
                                cx + (float) Math.cos(a2) * k * 1.7f, oy + (float) Math.sin(a2) * k * 1.2f, k * 0.05f * f,
                                ColorUtil.withAlpha(ink.bloom(), 0.45f * f * amount));
                    }
                }
            }
            case OBLIVION -> {
                // charge spiralling into the heart, and a broken ring of void turning slowly
                for (int i = 0; i < 14; i++) {
                    float life = ((time * 0.6f + hash(i, 70)) % 1f);
                    double a = hash(i, 71) * Math.PI * 2 + life * 3.2;
                    float r = k * (2.1f - 1.9f * life);
                    float x = cx + (float) Math.cos(a) * r, y = oy + (float) Math.sin(a) * r * 0.8f;
                    Render2D.glowDot(ctx, x, y, k * 0.012f, k * 0.07f, ColorUtil.withAlpha(life > 0.85f ? 0xFFFFFFFF : ink.hot(),
                            0.75f * (float) Math.sin(Math.PI * life) * amount));
                }
                for (int j = 0; j < 9; j++) {
                    float a1 = time * 0.35f + j * (float) (Math.PI * 2 / 9), a2 = a1 + 0.42f;
                    LotusGlow.soft(ctx, cx + (float) Math.cos(a1) * k * 1.95f, oy + (float) Math.sin(a1) * k * 1.56f,
                            cx + (float) Math.cos(a2) * k * 1.95f, oy + (float) Math.sin(a2) * k * 1.56f, k * 0.05f,
                            ColorUtil.withAlpha(ink.bloom(), 0.3f * amount));
                }
            }
        }
    }

    // ------------------------------------------------------------------ the intro (menu opening)

    /** Behind the flower, on the lotus clock {@code t}: what gathers before the bloom. */
    public static void introBack(DrawContext ctx, Model m, float cx, float cy, float k, float t, LotusGlow.Ink ink) {
        float oy = cy - k * 0.3f; // where the seed sits
        Render2D.batch(ctx, () -> {
            // light rays fanning out behind from the bloom until a while after the flash
            float rays = sm((t - Lotus.BLOOM) / (Lotus.FLASH - Lotus.BLOOM)) * (1f - sm((t - Lotus.FLASH - 0.2f) / 1.2f));
            if (rays > 0.01f) {
                int n = m == Model.OBLIVION ? 22 : 16;
                for (int i = 0; i < n; i++) {
                    double a = Math.toRadians(-90 + i * 360.0 / n + t * 12f + (i % 2) * 5);
                    float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                    float r1 = k * (i % 2 == 0 ? 2.6f : 1.8f);
                    LotusGlow.soft(ctx, cx + cs * k * 0.1f, oy + sn * k * 0.1f, cx + cs * r1, oy + sn * r1, k * (i % 2 == 0 ? 0.2f : 0.12f),
                            ColorUtil.withAlpha(ink.bloom(), 0.16f * rays));
                }
            }
            switch (m) {
                case OBLIVION -> { // lightning charging into the seed, harder and harder
                    float charge = sm(t / Lotus.BLOOM) * (1f - sm((t - Lotus.FLASH) / 0.05f));
                    if (charge > 0.01f) {
                        long frame = (long) (t * 18f);
                        int arcs = 2 + (int) (charge * 4);
                        for (int i = 0; i < arcs; i++) {
                            double a = Math.toRadians(hash(i, frame / 2) * 360f);
                            float r = k * (2.2f + 0.8f * hash(i, 11));
                            bolt(ctx, cx + (float) Math.cos(a) * r, oy + (float) Math.sin(a) * r * 0.7f, cx, oy, frame * 13 + i, 0.3f,
                                    Math.max(0.5f, k * 0.014f), ink.bloom(), charge * (0.5f + 0.5f * hash(i, frame)), 1);
                        }
                        Render2D.glowDot(ctx, cx, oy, k * 0.05f * charge, k * 0.6f * charge, ColorUtil.withAlpha(ink.hot(), 0.6f * charge));
                    }
                }
                case SENTINEL -> { // the shield: hexes fly in and lock into a ring
                    for (int i = 0; i < 12; i++) {
                        float p = sm((t - 0.12f - i * 0.03f) / 0.55f);
                        if (p <= 0f) continue;
                        double a = Math.toRadians(i * 30 - 90);
                        float rr = k * (1.25f + 2.2f * (1f - p));
                        float x = cx + (float) Math.cos(a) * rr, y = oy + (float) Math.sin(a) * rr;
                        float fade = p * (1f - sm((t - Lotus.FLASH - 0.05f) / 0.15f));
                        hex(ctx, x, y, k * 0.16f, (1f - p) * 120f, Math.max(0.5f, k * 0.012f), ColorUtil.withAlpha(ink.edge(), 0.85f * fade),
                                ColorUtil.withAlpha(ink.bloom(), 0.12f * fade));
                    }
                    float lock = sm((t - 0.75f) / 0.2f) * (1f - sm((t - Lotus.FLASH) / 0.12f));
                    if (lock > 0.01f) hex(ctx, cx, oy, k * 1.5f, 0f, Math.max(0.6f, k * 0.02f), ColorUtil.withAlpha(ink.edge(), 0.7f * lock), ColorUtil.withAlpha(ink.bloom(), 0.05f * lock));
                }
                case REVENANT -> { // two blades cross through the seed as the pod pops
                    float p = (t - Lotus.POP + 0.08f) / 0.22f;
                    float fade = 1f - sm((t - Lotus.POP - 0.25f) / 0.45f);
                    slash(ctx, cx - k * 1.8f, oy - k * 1.2f, cx + k * 1.8f, oy + k * 1.1f, k * 0.06f, Math.min(1f, p), fade, ink.bloom());
                    slash(ctx, cx + k * 1.8f, oy - k * 1.2f, cx - k * 1.8f, oy + k * 1.1f, k * 0.06f, Math.min(1f, p - 0.3f), fade, ink.bloom());
                }
                case NEXUS -> { // light gathering into the seed
                    for (int i = 0; i < 9; i++) {
                        float x = Lotus.clamp01((t - i * 0.025f) / 0.4f);
                        if (x <= 0f || x >= 1f) continue;
                        double a = Math.toRadians(i * 40 + x * 220);
                        float r = k * 1.8f * (float) Math.pow(1f - x, 1.4);
                        Render2D.glowDot(ctx, cx + (float) Math.cos(a) * r, oy + (float) Math.sin(a) * r * 0.85f, k * 0.025f, k * 0.12f,
                                ColorUtil.withAlpha(ink.hot(), 0.9f * (float) Math.sin(Math.PI * x)));
                    }
                }
            }
        });
    }

    /** Over the flower: the burst at full bloom. */
    public static void introFront(DrawContext ctx, Model m, float cx, float cy, float k, float t, LotusGlow.Ink ink) {
        float oy = cy - k * 0.45f;
        float x = t - Lotus.FLASH;
        if (x < -0.05f || x > 1.4f) return;
        Render2D.batch(ctx, () -> {
            float d = 0.8f;
            for (int s = 0; s < 2; s++) {
                float xs = x - s * 0.12f;
                if (xs <= 0f || xs >= d) continue;
                float p = xs / d, e = 1f - (1f - p) * (1f - p) * (1f - p);
                float reach = (m == Model.OBLIVION ? 3.4f : 2.4f) - s * 0.6f;
                shock(ctx, cx, oy, k * (0.25f + reach * e), Math.max(0.8f, k * 0.04f * (1f - p)), s == 0 ? 0xFFFFFFFF : ink.bloom(), (0.75f - s * 0.3f) * (1f - p) * (1f - p));
            }
            switch (m) {
                case OBLIVION -> {
                    float burst = 1f - sm(x / 0.55f);
                    if (burst > 0.01f && x >= 0f) {
                        long frame = (long) (t * 16f);
                        for (int i = 0; i < 8; i++) {
                            double a = Math.toRadians(-180 + i * 25.7 + hash(i, 3) * 10);
                            float r1 = k * (2.4f + 1.4f * hash(i, 4)) * (0.6f + 0.4f * sm(x / 0.12f));
                            bolt(ctx, cx, oy, cx + (float) Math.cos(a) * r1, oy + (float) Math.sin(a) * r1 * 0.75f, frame * 5 + i, 0.3f,
                                    Math.max(0.6f, k * 0.018f), ink.bloom(), burst, 2);
                        }
                    }
                    float flash = x < 0f ? 0f : (float) Math.exp(-x * 7f);
                    Render2D.glowDot(ctx, cx, oy, k * 0.3f * flash, k * 2.2f * flash, ColorUtil.withAlpha(0xFFFFFFFF, 0.55f * flash));
                }
                case SENTINEL -> { // the shield pulses outward and breaks into shards
                    float p = sm(x / 0.7f), fade = 1f - p;
                    if (fade > 0.01f && x >= 0f) {
                        hex(ctx, cx, oy, k * (1.5f + 1.6f * p), p * 20f, Math.max(0.6f, k * 0.03f * fade), ColorUtil.withAlpha(ink.edge(), 0.9f * fade), 0);
                        for (int i = 0; i < 12; i++) {
                            double a = Math.toRadians(i * 30 - 90);
                            float rr = k * (1.25f + 2.4f * p);
                            hex(ctx, cx + (float) Math.cos(a) * rr, oy + (float) Math.sin(a) * rr, k * 0.16f * (1f - 0.5f * p), p * 180f,
                                    Math.max(0.5f, k * 0.012f), ColorUtil.withAlpha(ink.edge(), 0.8f * fade), ColorUtil.withAlpha(ink.bloom(), 0.1f * fade));
                        }
                    }
                }
                case REVENANT -> { // blades flung out from the bloom
                    float p = sm(x / 0.75f), fade = 1f - sm((x - 0.25f) / 0.6f);
                    if (fade > 0.01f && x >= 0f) for (int i = 0; i < 8; i++) {
                        double a = Math.toRadians(-180 + i * 25.7 + 12);
                        float rr = k * (0.5f + 2.6f * p);
                        float bx = cx + (float) Math.cos(a) * rr, by = oy + (float) Math.sin(a) * rr * 0.8f;
                        blade(ctx, bx, by, k * 0.5f, k * 0.09f, (float) Math.toDegrees(a) + 90f + p * 200f,
                                ColorUtil.withAlpha(ink.edge(), 0.85f * fade), ColorUtil.withAlpha(ink.hot(), fade));
                    }
                }
                case NEXUS -> {
                    for (int i = 0; i < 8; i++) {
                        float p = Lotus.clamp01((x - (i % 4) * 0.07f) / 0.9f);
                        if (p <= 0f || p >= 1f) continue;
                        double a = Math.toRadians(-160 + i * 20.5 + (i % 2) * 11);
                        float dd = k * (0.6f + 0.9f * (1f - (1f - p) * (1f - p)));
                        Render2D.star(ctx, cx + (float) Math.cos(a) * dd, oy + (float) Math.sin(a) * dd * 0.85f, k * 0.09f * (float) Math.sin(Math.PI * p),
                                k * 0.02f * (float) Math.sin(Math.PI * p), 4, p * 120f, ColorUtil.withAlpha(i % 2 == 0 ? 0xFFFFFFFF : ink.hot(), 0.95f * (float) Math.sin(Math.PI * p)));
                    }
                }
            }
        });
    }


    // ------------------------------------------------------------------ Oblivion's menu lightning

    /** Oblivion's flashes: time is cut into slots, about a third of them hold one flash at a random moment. */
    private static final float ZAP_SLOT = 0.55f, ZAP_LEN = 0.2f;

    private static float zapStart(long i) {
        if (hash(i, 101) > 0.33f) return -1f;
        return i * ZAP_SLOT + hash(i, 102) * ZAP_SLOT * 0.6f;
    }

    /** Whether one of Oblivion's menu flashes started in (t0, t1]: the menu plays its soft buzz then. */
    public static boolean zapBetween(Model m, float t0, float t1) {
        if (m != Model.OBLIVION || t1 <= t0 || t1 - t0 > 1f) return false;
        for (long i = (long) Math.floor(t0 / ZAP_SLOT) - 1; i <= (long) (t1 / ZAP_SLOT); i++) {
            float st = zapStart(i);
            if (st >= 0f && st > t0 && st <= t1) return true;
        }
        return false;
    }

    /** One flash, {@code u} seconds old: a short bolt that flickers two or three times and is gone. */
    private static void zap(DrawContext ctx, long i, float u, float x, float y, float w, float h, LotusGlow.Ink ink) {
        long f = (long) (u * 45f);
        if (f > 0 && hash(i * 97 + f, 7) < 0.28f) return; // the flicker: some frames dark
        float a = (float) Math.sqrt(Math.max(0f, 1f - u / ZAP_LEN)) * (0.55f + 0.45f * hash(i * 97 + f, 8));
        int strikes = hash(i, 104) < 0.3f ? 2 : 1;
        for (int sIdx = 0; sIdx < strikes; sIdx++) {
            long id = i * 7 + sIdx;
            float kind = hash(id, 103);
            float ax, ay, bx, by, alpha = a, width = 0.6f;
            int side = (int) (hash(id, 105) * 4);
            float u0 = 0.06f + 0.7f * hash(id, 106), span = 0.1f + 0.2f * hash(id, 107);
            if (kind < 0.38f) { // along an edge
                float[] e = edge(side, u0, x, y, w, h), g = edge(side, Math.min(0.97f, u0 + span), x, y, w, h);
                ax = e[0]; ay = e[1]; bx = g[0]; by = g[1];
            } else if (kind < 0.62f) { // across a corner
                boolean left = hash(id, 108) < 0.5f, top = hash(id, 109) < 0.5f;
                float d1 = 30f + 70f * hash(id, 110), d2 = 25f + 60f * hash(id, 111);
                ax = left ? x + d1 : x + w - d1; ay = top ? y : y + h;
                bx = left ? x : x + w; by = top ? y + d2 : y + h - d2;
            } else if (kind < 0.84f) { // a faint arc across the glass
                ax = x + w * (0.1f + 0.8f * hash(id, 112)); ay = y + h * (0.1f + 0.8f * hash(id, 113));
                double ang = hash(id, 114) * Math.PI * 2;
                float len = 40f + 90f * hash(id, 115);
                bx = Math.max(x + 4, Math.min(x + w - 4, ax + (float) Math.cos(ang) * len));
                by = Math.max(y + 4, Math.min(y + h - 4, ay + (float) Math.sin(ang) * len));
                alpha *= 0.45f; width = 0.45f;
            } else { // leaping out of an edge into the screen
                float[] e = edge(side, u0, x, y, w, h);
                ax = e[0]; ay = e[1];
                float len = 30f + 60f * hash(id, 116), sway = (hash(id, 117) - 0.5f) * len;
                float nx = side == 2 ? -1 : side == 3 ? 1 : 0, ny = side == 0 ? -1 : side == 1 ? 1 : 0;
                bx = ax + nx * len + ny * sway; by = ay + ny * len + nx * sway;
            }
            bolt(ctx, ax, ay, bx, by, id * 1000 + f / 2, 0.2f, width, ink.bloom(), alpha, hash(id, 118) < 0.5f ? 1 : 0);
            float mx = (ax + bx) / 2f, my = (ay + by) / 2f, len = (float) Math.hypot(bx - ax, by - ay);
            Render2D.glowDot(ctx, mx, my, 0f, len * 1.1f, ColorUtil.withAlpha(ink.bloom(), 0.07f * alpha)); // the flash lighting the glass
            Render2D.glowDot(ctx, ax, ay, 0.7f, 6f, ColorUtil.withAlpha(ink.hot(), 0.6f * alpha));
            Render2D.glowDot(ctx, bx, by, 0.7f, 6f, ColorUtil.withAlpha(ink.hot(), 0.6f * alpha));
        }
    }

    private static float[] edge(int side, float u, float x, float y, float w, float h) {
        return switch (side) {
            case 0 -> new float[]{x + w * u, y};
            case 1 -> new float[]{x + w * u, y + h};
            case 2 -> new float[]{x, y + h * u};
            default -> new float[]{x + w, y + h * u};
        };
    }

    // ------------------------------------------------------------------ the menu intro's collapse and explosion

    /** The flower collapsing into a point ({@code p} 0..1): light and sparks rush in, the core turns white. */
    public static void implode(DrawContext ctx, Model m, float cx, float cy, float k, float p, LotusGlow.Ink ink) {
        float oy = cy - k * 0.4f;
        Render2D.batch(ctx, () -> {
            for (int i = 0; i < 28; i++) {
                double a = hash(i, 200) * Math.PI * 2;
                float q = Lotus.clamp01(p * (1.2f + 0.6f * hash(i, 201)) - 0.15f * hash(i, 202));
                if (q <= 0f || q >= 1f) continue;
                float r = k * (3.2f + 1.2f * hash(i, 203)) * (1f - q * q), tail = k * 0.5f * q;
                float x0 = cx + (float) Math.cos(a) * r, y0 = oy + (float) Math.sin(a) * r * 0.8f;
                float x1 = cx + (float) Math.cos(a) * (r + tail), y1 = oy + (float) Math.sin(a) * (r + tail) * 0.8f;
                LotusGlow.soft(ctx, x0, y0, x1, y1, Math.max(0.6f, k * 0.02f), ColorUtil.withAlpha(ink.hot(), 0.8f * (float) Math.sin(Math.PI * q)));
            }
            if (m == Model.OBLIVION) for (int i = 0; i < 3; i++) {
                double a = hash((long) (p * 20f), 210 + i) * Math.PI * 2;
                float r = k * (1.6f + hash(i, 211)) * (1f - p);
                bolt(ctx, cx + (float) Math.cos(a) * r, oy + (float) Math.sin(a) * r * 0.8f, cx, oy, (long) (p * 30f) * 7 + i, 0.3f,
                        Math.max(0.5f, k * 0.014f), ink.bloom(), 0.8f, 0);
            }
            float core = p * p;
            Render2D.glowDot(ctx, cx, oy, k * 0.12f * core, k * 1.6f * core, ColorUtil.withAlpha(ink.hot(), 0.7f * core));
            Render2D.glowDot(ctx, cx, oy, k * 0.06f * core, k * 0.5f * core, ColorUtil.withAlpha(0xFFFFFFFF, 0.9f * core));
        });
    }

    /**
     * The explosion {@code s} seconds after the collapse, centred on the flower whose petals met at
     * (cx, cy), filling a screen {@code W} by {@code H}: a white flash, shockwaves racing past the
     * edges, a shell of sparks, and the model's own debris (lightning, hexagon shards, blades, petals
     * of light).
     */
    public static void blast(DrawContext ctx, Model m, float cx, float cy, float k, float s, float W, float H, LotusGlow.Ink ink) {
        if (s < 0f || s > 1.6f) return;
        float oy = cy - k * 0.4f;
        float reach = (float) Math.hypot(Math.max(cx, W - cx), Math.max(oy, H - oy)) * 1.1f;
        Render2D.batch(ctx, () -> {
            float flash = (float) Math.exp(-s / 0.07f);
            if (flash > 0.01f) Render2D.rect(ctx, 0, 0, W, H, ColorUtil.withAlpha(ColorUtil.lerp(0xFFFFFFFF, ink.hot(), 0.35f), 0.8f * flash));
            float glow = (float) Math.exp(-s / 0.2f);
            Render2D.glowDot(ctx, cx, oy, k * 0.5f * glow, k * 4f * (0.6f + s * 3f) * glow, ColorUtil.withAlpha(ink.bloom(), 0.5f * glow));
            Render2D.glowDot(ctx, cx, oy, k * 0.25f * glow, k * 1.4f * glow, ColorUtil.withAlpha(0xFFFFFFFF, 0.9f * glow));
            // shockwaves: a white front, then the model's colour behind it
            for (int r = 0; r < 3; r++) {
                float sr = s - r * 0.06f;
                if (sr <= 0f) continue;
                float e = 1f - (float) Math.exp(-sr / (0.16f + r * 0.05f));
                float fade = (1f - Lotus.clamp01(sr / (0.65f + r * 0.1f)));
                shock(ctx, cx, oy, reach * e * (1f - r * 0.12f), Math.max(1f, k * (0.08f - r * 0.02f) * fade + 0.6f), r == 0 ? 0xFFFFFFFF : ink.bloom(),
                        (0.85f - r * 0.22f) * fade * fade);
            }
            // a shell of sparks streaking out
            float life = 1f - Lotus.clamp01(s / 1.1f);
            for (int i = 0; i < 56; i++) {
                double a = hash(i, 220) * Math.PI * 2;
                float v = 0.35f + 0.65f * hash(i, 221);
                float d = reach * 0.75f * v * (1f - (float) Math.exp(-s / 0.22f));
                float tail = k * (0.3f + 1.2f * v) * (float) Math.exp(-s / 0.3f) + 1f;
                float x1 = cx + (float) Math.cos(a) * d, y1 = oy + (float) Math.sin(a) * d * 0.85f;
                float x0 = cx + (float) Math.cos(a) * Math.max(0f, d - tail), y0 = oy + (float) Math.sin(a) * Math.max(0f, d - tail) * 0.85f;
                int c = i % 3 == 0 ? 0xFFFFFFFF : ink.hot();
                LotusGlow.soft(ctx, x0, y0, x1, y1, Math.max(0.7f, k * 0.022f), ColorUtil.withAlpha(c, 0.85f * life));
                Render2D.glowDot(ctx, x1, y1, Math.max(0.5f, k * 0.012f), k * 0.08f, ColorUtil.withAlpha(c, 0.7f * life));
            }
            switch (m) {
                case OBLIVION -> { // a storm of lightning out to the edges, flickering
                    float storm = 1f - sm(s / 0.55f);
                    if (storm > 0.01f) {
                        long f = (long) (s * 30f);
                        for (int i = 0; i < 12; i++) {
                            if (f > 0 && hash(i * 17 + f, 230) < 0.25f) continue;
                            double a = (i + hash(i, 231) * 0.8f) / 12.0 * Math.PI * 2;
                            float r1 = reach * (0.35f + 0.45f * hash(i, 232)) * (0.5f + 0.5f * sm(s / 0.08f));
                            bolt(ctx, cx, oy, cx + (float) Math.cos(a) * r1, oy + (float) Math.sin(a) * r1 * 0.8f, f * 11 + i, 0.26f,
                                    Math.max(0.7f, k * 0.02f), ink.bloom(), storm, 2);
                        }
                    }
                }
                case SENTINEL -> { // the shield shatters: a great hexagon racing out and shards spinning away
                    float p = 1f - (float) Math.exp(-s / 0.25f), fade = 1f - sm(s / 0.9f);
                    hex(ctx, cx, oy, k * 1.4f + reach * 0.5f * p, p * 30f, Math.max(0.8f, k * 0.04f * fade), ColorUtil.withAlpha(ink.edge(), 0.9f * fade), 0);
                    for (int i = 0; i < 22; i++) {
                        double a = hash(i, 240) * Math.PI * 2;
                        float d = reach * (0.2f + 0.5f * hash(i, 241)) * p;
                        hex(ctx, cx + (float) Math.cos(a) * d, oy + (float) Math.sin(a) * d * 0.85f, k * (0.1f + 0.14f * hash(i, 242)), s * (200f + 300f * hash(i, 243)),
                                Math.max(0.5f, k * 0.012f), ColorUtil.withAlpha(ink.edge(), 0.85f * fade), ColorUtil.withAlpha(ink.bloom(), 0.18f * fade));
                    }
                }
                case REVENANT -> { // a cross of slashes through the blast, blades flung away spinning
                    float p = Lotus.clamp01(s / 0.12f), fade = 1f - sm((s - 0.1f) / 0.5f);
                    slash(ctx, cx - reach * 0.5f, oy - reach * 0.28f, cx + reach * 0.5f, oy + reach * 0.28f, Math.max(1.5f, k * 0.06f), p, fade, ink.bloom());
                    slash(ctx, cx + reach * 0.5f, oy - reach * 0.28f, cx - reach * 0.5f, oy + reach * 0.28f, Math.max(1.5f, k * 0.06f), Lotus.clamp01((s - 0.04f) / 0.12f), fade, ink.bloom());
                    float bp = 1f - (float) Math.exp(-s / 0.3f), bf = 1f - sm((s - 0.2f) / 0.8f);
                    for (int i = 0; i < 12; i++) {
                        double a = (i + 0.5f * hash(i, 250)) / 12.0 * Math.PI * 2;
                        float d = k * 0.4f + reach * (0.3f + 0.25f * hash(i, 251)) * bp;
                        blade(ctx, cx + (float) Math.cos(a) * d, oy + (float) Math.sin(a) * d * 0.85f, k * 0.55f, k * 0.1f,
                                (float) Math.toDegrees(a) + 90f + s * 900f, ColorUtil.withAlpha(ink.edge(), 0.85f * bf), ColorUtil.withAlpha(ink.hot(), bf));
                    }
                }
                case NEXUS -> { // four-pointed stars of light scattering, slowing, twinkling out
                    for (int i = 0; i < 26; i++) {
                        double a = hash(i, 260) * Math.PI * 2;
                        float d = reach * (0.15f + 0.45f * hash(i, 261)) * (1f - (float) Math.exp(-s / 0.3f));
                        float tw = (float) Math.sin(Math.PI * Lotus.clamp01(s / (0.8f + 0.6f * hash(i, 262))));
                        Render2D.star(ctx, cx + (float) Math.cos(a) * d, oy + (float) Math.sin(a) * d * 0.85f, k * (0.08f + 0.08f * hash(i, 263)) * tw,
                                k * 0.02f * tw, 4, s * 90f, ColorUtil.withAlpha(i % 2 == 0 ? 0xFFFFFFFF : ink.hot(), 0.95f * tw));
                    }
                }
            }
        });
    }

    /** The kick of the explosion (units): every model shakes the screen, Oblivion hardest. */
    public static float[] blastShake(Model m, float s) {
        if (s < 0f) return new float[]{0f, 0f};
        float amp = (m == Model.OBLIVION ? 5f : m == Model.REVENANT ? 3.8f : 3f) * (float) Math.exp(-s / 0.11f);
        long f = (long) (s * 50f);
        return new float[]{(hash(f, 1) - 0.5f) * 2f * amp, (hash(f, 2) - 0.5f) * 2f * amp};
    }

    /** Screen shake for the intro (units): Oblivion's charge rattles, the burst kicks. */
    public static float[] shake(Model m, float t) {
        if (m != Model.OBLIVION) return new float[]{0f, 0f};
        float charge = sm((t - 0.3f) / (Lotus.BLOOM)) * (t < Lotus.FLASH ? 1f : 0f) * 0.9f;
        float kick = t >= Lotus.FLASH ? 3.2f * (float) Math.exp(-(t - Lotus.FLASH) * 6f) : 0f;
        float amp = charge + kick;
        long f = (long) (t * 40f);
        return new float[]{(hash(f, 1) - 0.5f) * 2f * amp, (hash(f, 2) - 0.5f) * 2f * amp};
    }

    // ------------------------------------------------------------------ the menu's ambient layer

    /** Now and then, along or across the menu window: the model's signature, quietly. */
    public static void ambient(DrawContext ctx, Model m, float x, float y, float w, float h, float time, LotusGlow.Ink ink) {
        if (m == Model.NEXUS) return;
        Render2D.batch(ctx, () -> {
            switch (m) {
                case OBLIVION -> { // quick, quiet flashes of lightning, each somewhere new
                    long first = (long) Math.floor((time - ZAP_LEN) / ZAP_SLOT) - 1, last = (long) (time / ZAP_SLOT);
                    for (long i = first; i <= last; i++) {
                        float st = zapStart(i);
                        if (st < 0f || time < st || time > st + ZAP_LEN) continue;
                        zap(ctx, i, time - st, x, y, w, h, ink);
                    }
                }
                case SENTINEL -> { // a band of hexagons sweeping across the glass
                    float period = 7f, ph = (time % period) / 2.4f;
                    if (ph < 1f) {
                        float band = x - h + (w + h * 2f) * ph;
                        float r = 9f, hw = r * 1.732f;
                        for (float yy = y + r; yy < y + h; yy += r * 1.5f) {
                            int row = Math.round((yy - y) / (r * 1.5f));
                            for (float xx = x + (row % 2) * hw / 2f; xx < x + w; xx += hw) {
                                float d = Math.abs((xx + (yy - y) * 0.6f) - band);
                                if (d > 60f) continue;
                                float a = (1f - d / 60f) * (float) Math.sin(Math.PI * ph);
                                hex(ctx, xx, yy, r * 0.92f, 0f, 0.5f, ColorUtil.withAlpha(ink.edge(), 0.16f * a), ColorUtil.withAlpha(ink.bloom(), 0.03f * a));
                            }
                        }
                    }
                }
                case REVENANT -> { // a blade glint cuts across a corner
                    float period = 4.6f;
                    long cycle = (long) (time / period);
                    float ph = (time - cycle * period) / 0.32f;
                    if (ph < 1.8f) {
                        boolean left = hash(cycle, 1) < 0.5f, top = hash(cycle, 2) < 0.5f;
                        float cx = left ? x : x + w, cy = top ? y : y + h, sx = left ? 1 : -1, sy = top ? 1 : -1;
                        float p = Math.min(1f, ph), fade = 1f - sm((ph - 0.8f) / 1f);
                        slash(ctx, cx + sx * 140f, cy - sy * 6f, cx - sx * 6f, cy + sy * 110f, 1.6f, p, fade * 0.8f, ink.bloom());
                    }
                }
                default -> { }
            }
        });
    }
}
