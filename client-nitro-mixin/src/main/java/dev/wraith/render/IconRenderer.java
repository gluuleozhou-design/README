package dev.wraith.render;

import dev.wraith.render.vector.Palette;
import dev.wraith.render.vector.Shape;
import dev.wraith.theme.Ui;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

/**
 * Draws {@link Icon}s on a 16x16 grid. Modules, sections and menu pages have pictures
 * ({@link Glyphs}) in the one colour passed in, so they follow the theme: hollow line art by
 * default (Settings > Appearance > Icon style), or filled two-tone pictures. The small controls
 * (chevrons, checks, crosses) are anti-aliased strokes with a 1.5-unit line.
 */
public final class IconRenderer {
    private static DrawContext c;
    private static float ox, oy, k, stroke;
    private static int col;
    private static final int[] PAL = new int[Palette.COUNT];

    private IconRenderer() {}

    public static void draw(DrawContext ctx, Icon icon, float x, float y, float size, int color) {
        draw(ctx, icon, x, y, size, color, 0f);
    }

    /** Draws {@code icon} in the square (x, y, size), optionally rotated about its centre. */
    public static void draw(DrawContext ctx, Icon icon, float x, float y, float size, int color, float rotationDeg) {
        MatrixStack ms = ctx.getMatrices();
        boolean rotate = Math.abs(rotationDeg) > 0.01f;
        if (rotate) {
            ms.push();
            ms.translate(x + size / 2f, y + size / 2f, 0f);
            ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotationDeg));
            ms.translate(-(x + size / 2f), -(y + size / 2f), 0f);
        }
        try {
            dev.wraith.config.ClientSettings st = dev.wraith.WraithClient.settingsOrNull();
            Shape glyph = st != null && st.iconStyle.is("Filled") ? Glyphs.get(icon) : Glyphs.outline(icon);
            if (glyph != null) {
                Palette.tones(color, Ui.theme().background | 0xFF000000, PAL);
                Render2D.shape(ctx, glyph, x, y, size / 16f, PAL);
                return;
            }
            Render2D.batch(ctx, () -> {
                c = ctx;
                ox = x;
                oy = y;
                k = size / 16f;
                stroke = Math.max(1.5f * k, Render2D.px() * 1.4f);
                col = color;
                shape(icon);
            });
        } finally {
            if (rotate) ms.pop();
        }
    }

    private static float X(float u) { return ox + u * k; }

    private static float Y(float v) { return oy + v * k; }

    private static void ln(float x1, float y1, float x2, float y2) {
        Render2D.line(c, X(x1), Y(y1), X(x2), Y(y2), stroke, col, true);
    }

    private static void poly(boolean closed, float... p) {
        for (int i = 0; i + 3 < p.length; i += 2) ln(p[i], p[i + 1], p[i + 2], p[i + 3]);
        if (closed && p.length >= 6) ln(p[p.length - 2], p[p.length - 1], p[0], p[1]);
    }

    private static void ring(float cx, float cy, float r) { Render2D.ring(c, X(cx), Y(cy), r * k, stroke, col); }

    private static void arc(float cx, float cy, float r, float a0, float a1) {
        Render2D.arc(c, X(cx), Y(cy), r * k, stroke, a0, a1, col);
    }

    private static void dot(float cx, float cy, float r) { Render2D.circle(c, X(cx), Y(cy), r * k, col); }

    private static void box(float x, float y, float w, float h, float r) {
        Render2D.outline(c, X(x) - stroke / 2f, Y(y) - stroke / 2f, w * k + stroke, h * k + stroke, r * k + stroke / 2f, stroke, col);
    }

    private static void arrowHead(float x, float y, float dirDeg, float len) {
        double a = Math.toRadians(dirDeg);
        for (int s = -1; s <= 1; s += 2) {
            double b = a + Math.PI + s * Math.toRadians(42);
            ln(x, y, x + (float) Math.cos(b) * len, y + (float) Math.sin(b) * len);
        }
    }

    private static void shape(Icon icon) {
        switch (icon) {
            case CROSSHAIR -> {
                ring(8, 8, 5.2f);
                ln(8, 1, 8, 3.8f); ln(8, 12.2f, 8, 15);
                ln(1, 8, 3.8f, 8); ln(12.2f, 8, 15, 8);
                dot(8, 8, 1.1f);
            }
            case PERSON -> {
                ring(8, 5.2f, 2.9f);
                arc(8, 15, 5.6f, 180, 360);
            }
            case BOLT -> poly(true, 9.2f, 1.2f, 3.2f, 9.2f, 7.8f, 9.2f, 6.8f, 14.8f, 12.8f, 6.8f, 8.2f, 6.8f);
            case EYE -> {
                float[] up = new float[30], dn = new float[30];
                for (int i = 0; i < 15; i++) {
                    float x = 1.2f + 13.6f * i / 14f;
                    float s = (float) Math.sin(Math.PI * i / 14f);
                    up[i * 2] = x; up[i * 2 + 1] = 8 - 4.6f * s;
                    dn[i * 2] = x; dn[i * 2 + 1] = 8 + 4.6f * s;
                }
                poly(false, up);
                poly(false, dn);
                ring(8, 8, 2.1f);
            }
            case EYE_OFF -> {
                float[] up = new float[30], dn = new float[30];
                for (int i = 0; i < 15; i++) {
                    float x = 1.2f + 13.6f * i / 14f;
                    float s = (float) Math.sin(Math.PI * i / 14f);
                    up[i * 2] = x; up[i * 2 + 1] = 8 - 4.6f * s;
                    dn[i * 2] = x; dn[i * 2 + 1] = 8 + 4.6f * s;
                }
                poly(false, up);
                poly(false, dn);
                ln(2.5f, 13.5f, 13.5f, 2.5f);
            }
            case CUBE -> {
                poly(true, 8, 1.5f, 14, 4.9f, 14, 11.1f, 8, 14.5f, 2, 11.1f, 2, 4.9f);
                poly(false, 2, 4.9f, 8, 8.3f, 14, 4.9f);
                ln(8, 8.3f, 8, 14.5f);
            }
            case DOTS -> {
                dot(3, 8, 1.6f);
                dot(8, 8, 1.6f);
                dot(13, 8, 1.6f);
            }
            case GHOST -> {
                arc(8, 7, 5.5f, 180, 360);
                ln(2.5f, 7, 2.5f, 13.6f);
                ln(13.5f, 7, 13.5f, 13.6f);
                poly(false, 2.5f, 13.6f, 4.3f, 12, 6.1f, 13.6f, 8, 12, 9.9f, 13.6f, 11.7f, 12, 13.5f, 13.6f);
                dot(6.1f, 7.6f, 1.05f);
                dot(9.9f, 7.6f, 1.05f);
            }
            case SEARCH -> {
                ring(7, 7, 4.6f);
                ln(10.4f, 10.4f, 14, 14);
            }
            case GEAR -> {
                ring(8, 8, 4.4f);
                ring(8, 8, 1.7f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                    ln(8 + cs * 4.6f, 8 + sn * 4.6f, 8 + cs * 6.6f, 8 + sn * 6.6f);
                }
            }
            case CHECK -> poly(false, 3, 8.6f, 6.4f, 12, 13, 4.4f);
            case CROSS -> {
                ln(4, 4, 12, 12);
                ln(12, 4, 4, 12);
            }
            case PLUS -> {
                ln(8, 3, 8, 13);
                ln(3, 8, 13, 8);
            }
            case INFO -> {
                ring(8, 8, 6.4f);
                dot(8, 5, 0.95f);
                ln(8, 7.6f, 8, 11.4f);
            }
            case WARNING -> {
                poly(true, 8, 1.8f, 14.6f, 13.6f, 1.4f, 13.6f);
                ln(8, 6, 8, 9.2f);
                dot(8, 11.4f, 0.9f);
            }
            case CHEVRON -> poly(false, 4, 6, 8, 10, 12, 6);
            case LAYOUT -> {
                box(2, 2, 12, 12, 2);
                ln(2, 6, 14, 6);
                ln(6.5f, 6, 6.5f, 14);
            }
            case FOLDER -> poly(true, 1.5f, 3.5f, 6, 3.5f, 7.6f, 5.3f, 14.5f, 5.3f, 14.5f, 13, 1.5f, 13);
            case SAVE -> {
                box(2, 2, 12, 12, 1.6f);
                poly(false, 5, 2, 5, 5.8f, 11, 5.8f, 11, 2);
                ln(5, 10.2f, 11, 10.2f);
            }
            case TRASH -> {
                ln(2.5f, 4, 13.5f, 4);
                poly(false, 6, 4, 6, 2, 10, 2, 10, 4);
                poly(false, 3.6f, 4, 4.6f, 14, 11.4f, 14, 12.4f, 4);
                ln(6.6f, 7, 6.6f, 11);
                ln(9.4f, 7, 9.4f, 11);
            }
            case PENCIL -> {
                poly(true, 11, 2, 14, 5, 5.8f, 13.2f, 2.3f, 13.7f, 2.8f, 10.2f);
                ln(9.4f, 3.6f, 12.4f, 6.6f);
            }
            case RESET -> {
                arc(8, 8, 5.6f, 40, 320);
                double a = Math.toRadians(320);
                float ex = 8 + (float) Math.cos(a) * 5.6f, ey = 8 + (float) Math.sin(a) * 5.6f;
                arrowHead(ex, ey, 320 + 90, 3.2f);
            }
            case PALETTE -> {
                ring(8, 8, 6.4f);
                dot(5.2f, 6.4f, 1.1f);
                dot(8.6f, 4.6f, 1.1f);
                dot(11.2f, 7.4f, 1.1f);
                dot(6.2f, 10.4f, 1.1f);
            }
            case KEY -> {
                ring(4.8f, 8, 3);
                ln(7.8f, 8, 14.6f, 8);
                ln(12, 8, 12, 10.8f);
                ln(14.4f, 8, 14.4f, 10.2f);
            }
            case SLIDERS -> {
                ln(2, 4.6f, 14, 4.6f);
                ln(2, 11.4f, 14, 11.4f);
                dot(5.4f, 4.6f, 1.9f);
                dot(10.6f, 11.4f, 1.9f);
            }
            case SPARK -> Render2D.star(c, X(8), Y(8), 6.8f * k, 1.7f * k, 4, 0f, col);
            case GAUGE -> {
                arc(8, 10.5f, 6.2f, 180, 360);
                ln(8, 10.5f, 11.2f, 6.4f);
                dot(8, 10.5f, 1.3f);
            }
            case MONITOR -> {
                box(1.5f, 2.2f, 13, 9, 1.6f);
                ln(8, 11.4f, 8, 13.8f);
                ln(5, 13.8f, 11, 13.8f);
            }
            case POWER -> {
                arc(8, 8.6f, 5.4f, -50, 230);
                ln(8, 1.6f, 8, 7.4f);
            }
            case HEART -> {
                arc(5.4f, 6.2f, 2.9f, 150, 360);
                arc(10.6f, 6.2f, 2.9f, 180, 390);
                ln(2.7f, 7.6f, 8, 13.6f);
                ln(13.3f, 7.6f, 8, 13.6f);
            }
            case TARGET -> {
                ring(8, 8, 6.3f);
                ring(8, 8, 3.4f);
                dot(8, 8, 1.1f);
            }
            case SWORD -> {
                ln(13.6f, 2.4f, 5.6f, 10.4f);
                poly(false, 13.6f, 2.4f, 13.8f, 5, 6.8f, 11.6f);
                ln(3.4f, 8.2f, 7.8f, 12.6f);
                ln(4.6f, 11.4f, 2.4f, 13.6f);
            }
            case SHIELD -> {
                poly(false, 8, 1.6f, 13.4f, 3.6f, 13.2f, 8.2f);
                poly(false, 8, 1.6f, 2.6f, 3.6f, 2.8f, 8.2f);
                arc(8, 5.2f, 9.2f, 38, 142);
                ln(8, 4.4f, 8, 11.6f);
            }
            case FOOD -> { // a drumstick
                float[] meat = new float[34];
                double rot = Math.toRadians(-42);
                for (int i = 0; i <= 16; i++) {
                    double t = Math.PI * 2 * i / 16;
                    double ex = Math.cos(t) * 4.3, ey = Math.sin(t) * 3.3;
                    meat[i * 2] = 6.4f + (float) (ex * Math.cos(rot) - ey * Math.sin(rot));
                    meat[i * 2 + 1] = 6.6f + (float) (ex * Math.sin(rot) + ey * Math.cos(rot));
                }
                poly(false, meat);
                ln(9.2f, 9.4f, 12.2f, 12.4f);
                ring(13.0f, 11.6f, 1.15f);
                ring(11.4f, 13.2f, 1.15f);
            }
            case GAPPLE -> { // an apple with a dimple, stem, leaf and a glint
                float[] apple = new float[66];
                for (int i = 0; i <= 32; i++) {
                    double t = Math.PI * 2 * i / 32;
                    double sx = Math.sin(t), cy = Math.cos(t);
                    double x = 8 + 5.3 * sx;
                    double y = 9.4 - 5.0 * cy * (cy > 0 ? 0.9 : 1.0);
                    if (cy > 0 && Math.abs(sx) < 0.38) y += (0.38 - Math.abs(sx)) * 3.2;   // dimple at the top
                    if (cy < 0 && Math.abs(sx) < 0.26) y -= (0.26 - Math.abs(sx)) * 1.8;   // and a softer one underneath
                    apple[i * 2] = (float) x;
                    apple[i * 2 + 1] = (float) y;
                }
                poly(false, apple);
                ln(8, 5.6f, 8.5f, 2.4f);
                poly(false, 8.4f, 3.6f, 10.4f, 1.9f, 12.8f, 2.4f, 11.0f, 4.1f, 8.4f, 3.6f);
                arc(8, 9.4f, 3.3f, 205, 250);
            }
            case STAR -> { // five-point outline
                float[] p = new float[22];
                for (int i = 0; i <= 10; i++) {
                    double a = Math.toRadians(-90 + 36 * i);
                    float r = i % 2 == 0 ? 6.4f : 2.7f;
                    p[i * 2] = 8 + (float) Math.cos(a) * r;
                    p[i * 2 + 1] = 8.4f + (float) Math.sin(a) * r;
                }
                poly(false, p);
            }
            case DROP -> { // a drop of water: Anti Web
                ln(8, 2.0f, 11.6f, 8.4f);
                ln(8, 2.0f, 4.4f, 8.4f);
                arc(8, 10.4f, 4.1f, 330, 570);
                arc(8, 10.4f, 2.2f, 150, 215); // the shine
            }
            case TAP -> { // a W key cap
                box(2.6f, 2.6f, 10.8f, 10.8f, 2.4f);
                poly(false, 4.9f, 6.0f, 6.3f, 10.4f, 8.0f, 7.2f, 9.7f, 10.4f, 11.1f, 6.0f);
            }
            case JUMP -> { // up off the ground
                ln(2.4f, 13.6f, 13.6f, 13.6f);
                ln(8, 11.0f, 8, 2.6f);
                arrowHead(8, 2.6f, -90, 3.2f);
                ln(4.6f, 11.2f, 5.6f, 11.2f);
                ln(10.4f, 11.2f, 11.4f, 11.2f);
            }
            case EDGE -> { // standing at a ledge that you don't step off
                poly(false, 1.4f, 9.0f, 9.4f, 9.0f, 9.4f, 14.6f);
                dot(5.2f, 2.6f, 1.2f);
                ln(5.2f, 4.0f, 5.2f, 7.0f);
                ln(5.2f, 7.0f, 4.0f, 8.8f);
                ln(5.2f, 7.0f, 6.4f, 8.8f);
                ln(9.4f, 3.2f, 9.4f, 4.6f); // a dashed line at the edge you won't cross
                ln(9.4f, 5.8f, 9.4f, 7.4f);
            }
            case OPTIMIZE -> { // a crystal with a glint: crystals that vanish faster
                poly(true, 7.0f, 2.4f, 11.6f, 7.4f, 7.0f, 14.4f, 2.4f, 7.4f);
                ln(2.4f, 7.4f, 11.6f, 7.4f);
                ln(7.0f, 2.4f, 7.0f, 14.4f);
                Render2D.star(c, X(12.6f), Y(3.2f), 2.8f * k, 0.8f * k, 4, 0f, col);
            }
            case BUCKET -> {
                poly(false, 2.6f, 5, 4.4f, 14, 11.6f, 14, 13.4f, 5);
                ln(2.4f, 5, 13.6f, 5);
                arc(8, 5, 5.4f, 180, 360);
                ln(5.2f, 9.4f, 10.8f, 9.4f);
            }
            case REFILL -> {
                box(2, 8, 12, 6, 1.4f);
                ln(8, 1.6f, 8, 6.4f);
                arrowHead(8, 6.4f, 90, 2.6f);
                ln(5, 11, 11, 11);
            }
            case SWAP -> {
                ln(2.4f, 5, 12.6f, 5);
                arrowHead(13.4f, 5, 0, 2.8f);
                ln(13.6f, 11, 3.4f, 11);
                arrowHead(2.6f, 11, 180, 2.8f);
            }
            case RETREAT -> {
                arc(8.6f, 8, 4.8f, 270, 450);
                ln(8.6f, 3.2f, 3, 3.2f);
                arrowHead(2.4f, 3.2f, 180, 2.6f);
                ln(8.6f, 12.8f, 5.6f, 12.8f);
            }
            case BOT -> {
                box(2.5f, 4.5f, 11, 8.5f, 2);
                dot(5.8f, 8.4f, 1.1f);
                dot(10.2f, 8.4f, 1.1f);
                ln(6, 11, 10, 11);
                ln(8, 4.5f, 8, 2.2f);
                dot(8, 1.6f, 0.9f);
                ln(2.5f, 8.5f, 1, 8.5f);
                ln(13.5f, 8.5f, 15, 8.5f);
            }
            case GRID -> {
                box(2, 2, 5, 5, 1.2f);
                box(9, 2, 5, 5, 1.2f);
                box(2, 9, 5, 5, 1.2f);
                box(9, 9, 5, 5, 1.2f);
            }
            case CLOCK -> {
                ring(8, 8, 6.3f);
                poly(false, 8, 4.4f, 8, 8, 10.8f, 9.8f);
            }
            case DOUBLE_CHEVRON -> {
                poly(false, 3, 3.5f, 7.5f, 8, 3, 12.5f);
                poly(false, 8.5f, 3.5f, 13, 8, 8.5f, 12.5f);
            }
            case STAIRS -> poly(false, 1.8f, 14, 1.8f, 11, 5.8f, 11, 5.8f, 7, 9.8f, 7, 9.8f, 3, 14.2f, 3);
            case ANCHOR -> {
                ring(8, 3.4f, 1.8f);
                ln(8, 5.2f, 8, 14);
                ln(5, 7.2f, 11, 7.2f);
                arc(8, 8.6f, 5.4f, 20, 160);
                arrowHead(3, 10.4f, 250, 2.2f);
                arrowHead(13, 10.4f, 290, 2.2f);
            }
            case SUN -> {
                ring(8, 8, 3.2f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                    ln(8 + cs * 5.2f, 8 + sn * 5.2f, 8 + cs * 6.8f, 8 + sn * 6.8f);
                }
            }
            case TRACERS -> {
                dot(3, 13, 1.3f);
                ln(3, 13, 13, 2.6f);
                ln(3, 13, 14, 8.4f);
                ln(3, 13, 8.2f, 2);
                dot(13, 2.6f, 0.9f);
                dot(14, 8.4f, 0.9f);
                dot(8.2f, 2, 0.9f);
            }
            case TAG -> {
                poly(true, 2, 2, 8.4f, 2, 14.2f, 7.8f, 7.8f, 14.2f, 2, 8.4f);
                dot(5.4f, 5.4f, 1.1f);
            }
            case PICKAXE -> {
                arc(8.6f, 10.6f, 8.2f, 225, 315);
                ln(8.6f, 4.8f, 3, 14);
            }
            case CHEST -> {
                box(1.8f, 3, 12.4f, 10.6f, 1.6f);
                ln(1.8f, 7.4f, 14.2f, 7.4f);
                box(7, 6.2f, 2, 2.6f, 0.4f);
            }
            case CHAT -> {
                box(1.8f, 2.4f, 12.4f, 8.6f, 2.4f);
                poly(false, 4.6f, 11, 4.2f, 14, 7.6f, 11);
            }
            case MUSIC -> {
                ln(6, 11.8f, 6, 3);
                ln(13, 10.2f, 13, 1.6f);
                ln(6, 3, 13, 1.6f);
                ln(6, 5.6f, 13, 4.2f);
                dot(4.2f, 12, 2);
                dot(11.2f, 10.4f, 2);
            }
            case LIST -> {
                for (int i = 0; i < 3; i++) {
                    dot(2.6f, 4 + i * 4, 1.1f);
                    ln(5.8f, 4 + i * 4, 14, 4 + i * 4);
                }
            }
            case BELL -> {
                arc(8, 7.4f, 4.4f, 180, 360);
                ln(3.6f, 7.4f, 3.6f, 11);
                ln(12.4f, 7.4f, 12.4f, 11);
                ln(2, 11.4f, 14, 11.4f);
                arc(8, 12.2f, 1.8f, 0, 180);
                ln(8, 1.6f, 8, 3);
            }
            case SNOWFLAKE -> {
                for (int i = 0; i < 3; i++) {
                    double a = Math.PI / 3 * i + Math.PI / 2;
                    float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                    ln(8 - cs * 6.4f, 8 - sn * 6.4f, 8 + cs * 6.4f, 8 + sn * 6.4f);
                    for (int s = -1; s <= 1; s += 2) {
                        float bx = 8 + cs * 3.8f * s, by = 8 + sn * 3.8f * s;
                        for (int t = -1; t <= 1; t += 2) {
                            double b = a + (s > 0 ? 0 : Math.PI) + t * Math.toRadians(40);
                            ln(bx, by, bx + (float) Math.cos(b) * 2.2f, by + (float) Math.sin(b) * 2.2f);
                        }
                    }
                }
            }
            case CRYSTAL -> {
                poly(true, 8, 1.6f, 13, 8, 8, 14.4f, 3, 8);
                poly(true, 8, 4.8f, 10.4f, 8, 8, 11.2f, 5.6f, 8);
            }
            case PEARL -> {
                ring(8, 8, 5.6f);
                ring(8, 8, 2.4f);
                dot(6.2f, 5.6f, 0.9f);
            }
            case SAFE_ANCHOR -> {
                box(1.5f, 5, 7.5f, 9, 1.4f);
                ring(5.25f, 9.5f, 1.6f);
                poly(true, 12.2f, 3.2f, 15, 4.4f, 14.8f, 9.4f, 12.2f, 12.6f, 9.6f, 9.4f, 9.4f, 4.4f);
            }
            case DOUBLE_POP -> {
                ring(5.6f, 9.6f, 3.6f);
                ring(10.6f, 6.4f, 3.6f);
                ln(14.2f, 1.6f, 15.2f, 0.8f);
                ln(1.8f, 14.6f, 0.8f, 15.4f);
                dot(8.1f, 8, 0.9f);
            }
            case TOTEM -> {
                box(5, 1.5f, 6, 5.5f, 1.2f);
                dot(6.8f, 4, 0.7f);
                dot(9.2f, 4, 0.7f);
                box(5.5f, 7.5f, 5, 6.5f, 1);
                poly(false, 5.5f, 8.5f, 2, 7.2f, 2.6f, 10.4f, 5.5f, 11);
                poly(false, 10.5f, 8.5f, 14, 7.2f, 13.4f, 10.4f, 10.5f, 11);
            }
            case CURSOR -> poly(true, 4, 1.8f, 4, 13.6f, 7, 10.8f, 9.2f, 14.8f, 11, 14, 8.8f, 10, 12.6f, 10);
            case TRIGGER -> {
                ln(8, 1, 8, 5.2f);
                ln(8, 10.8f, 8, 15);
                ln(1, 8, 5.2f, 8);
                ln(10.8f, 8, 15, 8);
                ring(8, 8, 3.2f);
                dot(8, 8, 0.9f);
            }
            case AURA -> {
                dot(8, 8, 1.6f);
                arc(8, 8, 4.4f, 200, 340);
                arc(8, 8, 4.4f, 20, 160);
                arc(8, 8, 7, 250, 380);
                arc(8, 8, 7, 70, 200);
            }
            case REACH -> {
                ln(2, 4.5f, 2, 11.5f);
                ln(2, 8, 13.4f, 8);
                arrowHead(14, 8, 0, 3);
                dot(7.5f, 8, 0.9f);
            }
            case SMASH -> {
                ln(3.4f, 10.4f, 8.6f, 5.2f);
                ring(10.6f, 3.6f, 2.4f);
                ln(1.6f, 14.2f, 5, 14.2f);
                ln(7, 15, 10.4f, 15);
                ln(12.2f, 12.8f, 14.8f, 11.4f);
            }
            case STUN -> {
                poly(true, 8, 1.6f, 13.4f, 3.6f, 13, 9, 8, 14.4f, 3, 9, 2.6f, 3.6f);
                poly(false, 8.6f, 3, 6.8f, 6.6f, 9.4f, 8.2f, 7.2f, 12.2f);
            }
            case BREACH -> {
                poly(true, 4, 2, 6.4f, 2, 8, 3.6f, 9.6f, 2, 12, 2, 13.4f, 5.4f, 11.8f, 6.4f, 11.8f, 14, 4.2f, 14, 4.2f, 6.4f, 2.6f, 5.4f);
                ln(1, 15, 9.6f, 6.4f);
                arrowHead(10.4f, 5.6f, -45, 2.6f);
            }
            case WINGS -> {
                poly(false, 7.4f, 3, 4.4f, 2.4f, 1.6f, 5, 2.2f, 10.6f, 4.2f, 14, 7.4f, 9);
                poly(false, 8.6f, 3, 11.6f, 2.4f, 14.4f, 5, 13.8f, 10.6f, 11.8f, 14, 8.6f, 9);
                ln(3.6f, 6.4f, 6.6f, 6);
                ln(12.4f, 6.4f, 9.4f, 6);
            }
            case WEB -> {
                for (int i = 0; i < 4; i++) {
                    double a = Math.PI / 4 * i;
                    float cs = (float) Math.cos(a) * 6.8f, sn = (float) Math.sin(a) * 6.8f;
                    ln(8 - cs, 8 - sn, 8 + cs, 8 + sn);
                }
                ring(8, 8, 2.6f);
                ring(8, 8, 5.2f);
            }
            case POTION -> {
                poly(false, 6.4f, 1.8f, 6.4f, 5.6f, 3, 9.6f);
                poly(false, 9.6f, 1.8f, 9.6f, 5.6f, 13, 9.6f);
                arc(8, 10.2f, 5, 330, 570);
                ln(5.6f, 1.8f, 10.4f, 1.8f);
                ln(4.6f, 10.6f, 11.4f, 10.6f);
            }
            case FEATHER -> {
                poly(false, 3, 13, 6.2f, 9.8f, 9.2f, 6.8f, 12.6f, 2.4f, 14, 2, 13.6f, 3.4f, 11.6f, 8.2f, 8.8f, 10.6f, 6.2f, 9.8f);
                ln(3, 13, 1.8f, 14.2f);
                ln(9.2f, 6.8f, 12.2f, 6.6f);
            }
            case CLOAK -> {
                poly(false, 8, 1.6f, 4.4f, 4.4f, 3.2f, 9.6f, 1.8f, 14.4f, 14.2f, 14.4f, 12.8f, 9.6f, 11.6f, 4.4f, 8, 1.6f);
                arc(8, 7.2f, 2.8f, 0, 180);
                dot(6.9f, 7.6f, 0.6f);
                dot(9.1f, 7.6f, 0.6f);
            }
            case MACE -> {
                ln(3, 13, 9.2f, 6.8f);
                ring(10.8f, 5.2f, 3.4f);
                ln(10.8f, 0.6f, 10.8f, 1.8f);
                ln(15.4f, 5.2f, 14.2f, 5.2f);
                ln(14f, 2f, 13.2f, 2.8f);
            }
            case CART -> { // a minecart: the tub, its rim and two wheels
                poly(true, 2, 4.5f, 14, 4.5f, 12.4f, 10.6f, 3.6f, 10.6f);
                ln(4.4f, 7.4f, 11.6f, 7.4f);
                ring(5.4f, 12.8f, 1.3f);
                ring(10.6f, 12.8f, 1.3f);
            }
            case CROSSBOW -> { // a crossbow: the stock, the limbs across it and a drawn string
                ln(3, 13, 12.6f, 3.4f);
                ln(5.8f, 2.6f, 13.4f, 10.2f);
                ln(5.8f, 2.6f, 8.2f, 7.8f);
                ln(8.2f, 7.8f, 13.4f, 10.2f);
                arrowHead(12.6f, 3.4f, -45, 2.4f);
            }
            case AIR_ANCHOR -> { // two anchors, the second stood on top of the first: Auto Air Place
                box(4.5f, 1.5f, 7, 5.5f, 1.2f);
                dot(8, 4.3f, 0.8f);
                box(2, 8.5f, 12, 6, 1.4f);
                ln(2, 10.8f, 14, 10.8f);
                dot(8, 12.6f, 0.8f);
            }
            case ANCHOR_BLOCK -> {
                box(2, 2.5f, 12, 11.5f, 1.6f);
                ln(2, 6, 14, 6);
                ring(8, 9.6f, 2.2f);
                dot(8, 9.6f, 0.8f);
            }
            case AXE -> {
                ln(4, 14, 10.4f, 4.6f);
                poly(true, 8.6f, 3.2f, 11.8f, 1.4f, 14.6f, 4.8f, 13.2f, 8.2f, 11, 6.6f);
            }
            case COPY -> {
                box(5, 5, 9, 9, 1.6f);
                poly(false, 2, 10.4f, 2, 3.6f, 3.6f, 2, 10.4f, 2);
            }
            case MOVE -> {
                ln(8, 1.5f, 8, 14.5f);
                ln(1.5f, 8, 14.5f, 8);
                arrowHead(8, 1.5f, 270, 2.6f);
                arrowHead(8, 14.5f, 90, 2.6f);
                arrowHead(1.5f, 8, 180, 2.6f);
                arrowHead(14.5f, 8, 0, 2.6f);
            }
        }
    }
}
