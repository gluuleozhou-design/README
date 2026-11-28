package dev.wraith.render;

import dev.wraith.render.vector.Shape;
import dev.wraith.render.vector.ShapeBuilder;

import static dev.wraith.render.vector.Palette.BASE;
import static dev.wraith.render.vector.Palette.DEEP;
import static dev.wraith.render.vector.Palette.GLINT;
import static dev.wraith.render.vector.Palette.LIGHT;
import static dev.wraith.render.vector.Palette.SHADE;

/**
 * Wraith's filled icons: flat two-tone pictures on the same 16-unit grid as the line icons, lit
 * from the top left. Modules, sections, categories and menu pages use these; small controls
 * (chevrons, checks, crosses) stay as line icons. Built once, then drawn from cache.
 */
public final class Glyphs {
    private static final Shape[] CACHE = new Shape[Icon.values().length];
    private static Lotus.Form logoForm;
    private static final boolean[] TRIED = new boolean[Icon.values().length];

    private Glyphs() {}

    private static final Shape[] LINE_CACHE = new Shape[Icon.values().length];
    private static final boolean[] LINE_TRIED = new boolean[Icon.values().length];

    /** The filled picture for {@code icon}, or null when it's a line icon. */
    public static Shape get(Icon icon) {
        int i = icon.ordinal();
        if (icon == Icon.LOGO) { // the logo follows the model's lotus
            Lotus.Form f = Lotus.forModel(dev.wraith.model.Models.current());
            if (f != logoForm) {
                logoForm = f;
                Lotus.Form keep = Lotus.form();
                Lotus.use(f);
                ShapeBuilder b = new ShapeBuilder();
                CACHE[i] = build(icon, b) ? b.build() : null;
                TRIED[i] = true;
                Lotus.use(keep);
            }
            return CACHE[i];
        }
        if (!TRIED[i]) {
            TRIED[i] = true;
            ShapeBuilder b = new ShapeBuilder();
            CACHE[i] = build(icon, b) ? b.build() : null;
        }
        return CACHE[i];
    }

    /**
     * The same picture as line art: the very same shapes, drawn as one-colour outlines with round
     * ends and a few detail lines (glints, small marks), hollow inside. The lotus stays filled:
     * it's the logo. Null when it's a line icon already.
     */
    public static Shape outline(Icon icon) {
        if (icon == Icon.LOGO) return get(icon);
        int i = icon.ordinal();
        if (!LINE_TRIED[i]) {
            LINE_TRIED[i] = true;
            ShapeBuilder b = new ShapeBuilder(true);
            LINE_CACHE[i] = build(icon, b) ? b.build() : null;
        }
        return LINE_CACHE[i];
    }

    private static boolean build(Icon icon, ShapeBuilder b) {
        switch (icon) {
            case MACE -> mace(b);
            case SWORD -> sword(b);
            case CRYSTAL -> crystal(b);
            case HELMET -> helmet(b);
            case HEART -> heart(b);
            case POTION -> potion(b);
            case LOGO -> Lotus.icon(b, 8f, 9.4f, 7.4f, 1.0f);
            case CART -> cart(b);
            case CROSSBOW -> crossbow(b);
            // categories and menu pages
            case CROSSHAIR -> crosshair(b);
            case PERSON -> person(b);
            case BOLT -> bolt(b);
            case EYE -> eye(b);
            case STAR -> star(b);
            case POWER -> power(b);
            case MOVE -> move(b);
            case FOLDER -> folder(b);
            case GEAR -> gear(b);
            case BLOSSOM -> blossom(b);
            case MOUSE -> mouse(b);
            case BRIDGE -> bridge(b);
            // combat
            case ANCHOR_BLOCK -> anchorBlock(b, 1.4f, 1.6f, 13.2f, 13.0f, true);
            case SAFE_ANCHOR -> safeAnchor(b);
            case AIR_ANCHOR -> airAnchor(b);
            case DROP -> drop(b);
            case SPARK -> spark(b);
            case GAPPLE -> gapple(b);
            case DOUBLE_POP -> doublePop(b);
            case RETREAT -> retreat(b);
            case TOTEM -> totem(b);
            case WEB -> web(b);
            case TAP -> tap(b);
            case BOT -> bot(b);
            case OPTIMIZE -> optimize(b);
            case CURSOR -> cursor(b);
            case JUMP -> jump(b);
            case AURA -> aura(b);
            case TAG -> tag(b);
            case REFILL -> refill(b);
            case REACH -> reach(b);
            case AXE -> axe(b);
            case TRIGGER -> trigger(b);
            case BUCKET -> bucket(b);
            case SWAP -> swap(b);
            case SMASH -> smash(b);
            case PEARL -> pearl(b);
            case STUN -> stun(b);
            // movement and player
            case WINGS -> wings(b);
            case EDGE -> edge(b);
            case DOUBLE_CHEVRON -> chevrons(b);
            case FOOD -> food(b);
            case PICKAXE -> pickaxe(b);
            // render
            case CHEST -> chest(b);
            case CUBE -> cube(b);
            case TARGET -> target(b);
            case HOUSE -> house(b);
            case GHOST -> ghost(b);
            case SUN -> sun(b);
            case TRACERS -> tracers(b);
            // client and HUD
            case LIST -> list(b);
            case SLIDERS -> sliders(b);
            case CLOAK -> cloak(b);
            case MONITOR -> monitor(b);
            case BELL -> bell(b);
            case PULSE -> pulse(b);
            case LAYOUT -> layout(b);
            case GAUGE -> gauge(b);
            default -> {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ helpers

    /** Corners of a regular polygon. */
    static float[] ngon(float cx, float cy, float r, int n, float startDeg) {
        float[] p = new float[n * 2];
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(startDeg + 360.0 * i / n);
            p[i * 2] = cx + (float) Math.cos(a) * r;
            p[i * 2 + 1] = cy + (float) Math.sin(a) * r;
        }
        return p;
    }

    /** Two-tone light from the top left: the next fill is split on the diagonal through (cx, cy). */
    private static ShapeBuilder lit(ShapeBuilder b, float cx, float cy) {
        return b.split(SHADE, cx - 8f, cy + 8f, cx + 8f, cy - 8f);
    }

    private static ShapeBuilder lit(ShapeBuilder b) { return lit(b, 8f, 8f); }

    /** A heater shield's outline (local, about 12 x 14 around (8, 8.1)). */
    private static ShapeBuilder shieldPath(ShapeBuilder b) {
        return b.move(8f, 1.2f).quad(11.6f, 2.8f, 14.2f, 2.6f).line(14.0f, 7.6f).quad(13.4f, 12.6f, 8f, 15.0f)
                .quad(2.6f, 12.6f, 2.0f, 7.6f).line(1.8f, 2.6f).quad(4.4f, 2.8f, 8f, 1.2f);
    }

    // ------------------------------------------------------------------ the section set

    /** A flanged mace: a block head across the handle, lit on its upper end, with a cap behind. */
    private static void mace(ShapeBuilder b) {
        b.rrect(SHADE, 12.7f, 0.7f, 2.5f, 2.5f, 0.55f);
        b.rpolyv(LIGHT, new float[]{0.5f, 0.3f, 0f, 0f, 0.3f, 0.55f, 0.55f},
                1.25f, 11.6f, 2.7f, 11.6f, 8.9f, 5.4f, 10.3f, 6.8f, 4.22f, 12.9f, 4.22f, 14.55f, 1.25f, 14.55f);
        float cx = 10.72f, cy = 4.95f, hl = 3.96f, hs = 2.91f;
        b.rotate(45f, cx, cy);
        b.split(SHADE, cx, cy + 9f, cx, cy - 9f).rrect(BASE, cx - hl, cy - hs, hl * 2f, hs * 2f, 0.8f);
        b.rpoly(DEEP, 0.3f, cx - 2.62f, cy - 1.8f, cx - 1.0f, cy + 0.1f, cx - 2.62f, cy + 2.05f);
        b.rpoly(DEEP, 0.3f, cx + 2.7f, cy - 1.95f, cx + 2.66f, cy + 1.88f, cx + 1.15f, cy + 0.1f);
        b.identity();
    }

    /** A broad sword pointing to the top right: blade lit along one side of its ridge, darker hilt. */
    private static void sword(ShapeBuilder b) {
        b.rotate(45f, 8f, 8f);
        b.rrect(SHADE, 6.2f, 14.1f, 3.6f, 2.2f, 0.65f);
        b.rrect(SHADE, 7.0f, 11.4f, 2.0f, 3.2f, 0.2f);
        b.split(BASE, 8f, 12f, 8f, -2f).rpolyv(LIGHT, new float[]{0.4f, 0.35f, 0f, 0f, 0.35f},
                8f, -0.5f, 9.9f, 2.7f, 9.9f, 10.6f, 6.1f, 10.6f, 6.1f, 2.7f);
        b.rrect(SHADE, 4.45f, 10.05f, 7.1f, 1.7f, 0.65f);
        b.identity();
    }

    /** An end crystal from above: a hexagonal frame, three spokes and the crystal in the middle. */
    private static void crystal(ShapeBuilder b) {
        float rot = -101f;
        // line art: the frame is its outer edge, and the spokes run out to it
        if (b.lineArt()) b.rpoly(LIGHT, 1.8f, ngon(8f, 8f, 7.45f, 6, rot));
        else b.rband(LIGHT, 1.8f, ngon(8f, 8f, 7.45f, 6, rot), 1.0f, ngon(8f, 8f, 5.3f, 6, rot));
        float spoke = b.lineArt() ? 7.0f : 5.5f;
        for (int k = 0; k < 3; k++) {
            double a = Math.toRadians(rot + 60 + 120 * k);
            float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
            b.capsule(SHADE, 8f + cs * 2.4f, 8f + sn * 2.4f, 8f + cs * spoke, 8f + sn * spoke, 1.35f);
        }
        b.rpoly(BASE, 1.05f, ngon(8f, 8f, 3.3f, 6, rot));
    }

    /** A netherite helmet from the front: domed, with a lit band, the visor and its nose guard. */
    private static void helmet(ShapeBuilder b) {
        float[] r = {5.2f, 5.2f, 0.7f, 0.3f, 0f, 0f, 0.3f, 0.7f};
        float[] body = {1.25f, 2.0f, 14.75f, 2.0f, 14.25f, 13.95f, 9.99f, 13.95f, 9.99f, 13.1f, 5.66f, 13.1f, 5.66f, 13.95f, 1.75f, 13.95f};
        b.rpolyv(BASE, r, body);
        float dx = -6.28f, dy = 10.25f;
        b.shading().clip(7.97f, 2.05f, 7.97f + dx, 2.05f + dy).clip(13.75f + dx, 4.21f + dy, 13.75f, 4.21f).rpolyv(LIGHT, r, body);
        if (b.lineArt()) {
            // the visor opening with the nose guard coming down into it, as one outline
            b.rpolyv(DEEP, new float[]{1.6f, 0.3f, 1.2f, 1.2f, 0.3f, 1.6f, 1.6f, 0.7f, 0.35f, 0.35f, 0.7f, 1.6f},
                    2.87f, 6.86f, 6.78f, 6.86f, 6.78f, 10.07f, 9.22f, 10.07f, 9.22f, 6.86f, 13.13f, 6.86f, 13.13f, 10.98f,
                    9.99f, 10.98f, 9.99f, 13.1f, 5.66f, 13.1f, 5.66f, 10.98f, 2.87f, 10.98f);
            return;
        }
        b.rpolyv(DEEP, new float[]{1.6f, 1.6f, 1.6f, 0.7f, 0.35f, 0.35f, 0.7f, 1.6f},
                2.87f, 6.86f, 13.13f, 6.86f, 13.13f, 10.98f, 9.99f, 10.98f, 9.99f, 13.1f, 5.66f, 13.1f, 5.66f, 10.98f, 2.87f, 10.98f);
        b.rpolyv(LIGHT, new float[]{0f, 0f, 1.2f, 1.2f}, 6.78f, 5.8f, 9.22f, 5.8f, 9.22f, 10.07f, 6.78f, 10.07f);
    }

    /** A heart, split light and dark down the middle, with a glint. */
    private static void heart(ShapeBuilder b) {
        b.move(8f, 14.4f).cubic(4.4f, 11.8f, 0.9f, 8.8f, 1.1f, 5.4f).cubic(1.3f, 2.3f, 4.1f, 1.3f, 5.6f, 1.9f)
                .cubic(6.7f, 2.3f, 7.6f, 3.4f, 8f, 4.4f).cubic(8.4f, 3.4f, 9.3f, 2.3f, 10.4f, 1.9f)
                .cubic(11.9f, 1.3f, 14.7f, 2.3f, 14.9f, 5.4f).cubic(15.1f, 8.8f, 11.6f, 11.8f, 8f, 14.4f);
        b.split(SHADE, 8f, 16f, 8f, 0f).fill(BASE);
        b.brush(GLINT, 1.3f, 0.5f, 3.1f, 6.6f, 3.3f, 5.0f, 4.1f, 3.9f, 5.3f, 3.5f);
    }

    /** A splash potion: round flask, liquid in the lower part, lip on top and a glint. */
    private static void potion(ShapeBuilder b) {
        b.rrect(SHADE, 6.45f, 3.0f, 3.1f, 4.0f, 0.3f);
        b.circle(SHADE, 8f, 10.3f, 5.1f);
        if (b.lineArt()) {
            // the liquid is its surface: one gently waving line across the flask
            float[] w = new float[22];
            for (int i = 0; i < 11; i++) {
                float x = 3.1f + 9.8f * i / 10f;
                w[i * 2] = x;
                w[i * 2 + 1] = 9.3f + 0.5f * (float) Math.sin((x - 3.1f) / 9.8f * Math.PI * 2);
            }
            b.brush(BASE, 1f, 1f, w);
            b.brush(GLINT, 1f, 1f, 4.6f, 7.9f, 5.0f, 7.0f, 6.0f, 6.2f);
            b.rrect(LIGHT, 5.5f, 1.4f, 5.0f, 2.1f, 0.75f);
            return;
        } else {
            b.clip(16f, 8.1f, 0f, 9.3f).split(DEEP, 3f, 16f, 13f, 6f).circle(BASE, 8f, 10.3f, 4.0f);
        }
        b.rrect(LIGHT, 5.5f, 1.4f, 5.0f, 2.1f, 0.75f);
        b.shading().circle(LIGHT, 6.4f, 11.6f, 0.75f);
        b.shading().circle(LIGHT, 9.0f, 12.9f, 0.5f);
        b.brush(GLINT, 1.2f, 0.45f, 4.4f, 9.6f, 4.9f, 7.9f, 6.0f, 6.9f);
    }

    /** A TNT minecart: the tub with its rim, the TNT peeking over it, and two wheels. */
    private static void cart(ShapeBuilder b) {
        b.rrect(SHADE, 4.6f, 0.9f, 6.8f, 4.4f, 0.55f);
        b.rrect(LIGHT, 4.6f, 2.0f, 6.8f, 1.4f, 0.15f);
        lit(b).rpoly(BASE, 0.7f, 1.4f, 5.0f, 14.6f, 5.0f, 13.0f, 11.8f, 3.0f, 11.8f);
        b.rrect(LIGHT, 0.6f, 4.2f, 14.8f, 1.9f, 0.75f);
        b.circle(DEEP, 4.7f, 13.0f, 2.0f);
        b.circle(DEEP, 11.3f, 13.0f, 2.0f);
        b.circle(LIGHT, 4.7f, 13.0f, 0.75f);
        b.circle(LIGHT, 11.3f, 13.0f, 0.75f);
    }

    /** A loaded crossbow pointing to the top right: stock, curved limbs, string and bolt. */
    private static void crossbow(ShapeBuilder b) {
        b.rotate(45f, 8f, 8f);
        b.rpolyv(SHADE, new float[]{0.35f, 0.35f, 0f, 0.5f, 0.5f, 0f}, 7.0f, 4.6f, 9.0f, 4.6f, 9.0f, 12.6f, 10.3f, 15.4f, 5.7f, 15.4f, 7.0f, 12.6f);
        b.capsule(LIGHT, 1.9f, 8.4f, 8f, 10.6f, 0.75f);
        b.capsule(LIGHT, 14.1f, 8.4f, 8f, 10.6f, 0.75f);
        b.split(BASE, 8f, 16f, 8f, 0f).move(1.2f, 9.0f).quad(2.0f, 4.8f, 8f, 4.4f).quad(14.0f, 4.8f, 14.8f, 9.0f)
                .line(13.2f, 8.4f).quad(12.4f, 6.4f, 8f, 6.2f).quad(3.6f, 6.4f, 2.8f, 8.4f).fill(LIGHT);
        b.capsule(GLINT, 8f, 10.6f, 8f, 2.6f, 1.05f);
        b.rpoly(GLINT, 0.3f, 8f, 0.3f, 9.6f, 3.1f, 6.4f, 3.1f);
        b.identity();
    }

    // ------------------------------------------------------------------ categories and menu pages

    private static void crosshair(ShapeBuilder b) {
        lit(b).ring(BASE, 8f, 8f, 6.1f, 4.2f);
        for (int i = 0; i < 4; i++) {
            float dx = i == 0 ? 1 : i == 1 ? -1 : 0, dy = i == 2 ? 1 : i == 3 ? -1 : 0;
            b.capsule(LIGHT, 8f + dx * 2.5f, 8f + dy * 2.5f, 8f + dx * 7.6f, 8f + dy * 7.6f, 1.5f);
        }
        b.circle(LIGHT, 8f, 8f, 1.15f);
    }

    private static void person(ShapeBuilder b) {
        lit(b, 8f, 4.9f).circle(BASE, 8f, 4.9f, 3.3f);
        lit(b, 8f, 12f).move(1.6f, 15.2f).earc(8f, 15.2f, 6.4f, 6.2f, 180f, 360f).fill(BASE);
    }

    private static void bolt(ShapeBuilder b) {
        lit(b).rpoly(BASE, 0.55f, 10.2f, 0.8f, 3.2f, 9.3f, 7.5f, 9.3f, 5.8f, 15.2f, 12.8f, 6.6f, 8.5f, 6.6f);
    }

    private static void eye(ShapeBuilder b) {
        b.move(0.6f, 8f).quad(8f, 0.2f, 15.4f, 8f).quad(8f, 15.8f, 0.6f, 8f).fill(SHADE);
        lit(b).circle(BASE, 8f, 8f, 3.5f);
        b.circle(DEEP, 8f, 8f, 1.55f);
        b.circle(GLINT, 9.35f, 6.65f, 0.8f);
    }

    private static void star(ShapeBuilder b) {
        float[] p = new float[20], r = new float[10];
        for (int i = 0; i < 10; i++) {
            double a = Math.toRadians(-90 + 36 * i);
            float rad = i % 2 == 0 ? 7.6f : 3.3f;
            p[i * 2] = 8f + (float) Math.cos(a) * rad;
            p[i * 2 + 1] = 8.7f + (float) Math.sin(a) * rad;
            r[i] = i % 2 == 0 ? 0.9f : 0.45f;
        }
        lit(b, 8f, 8.7f).rpolyv(BASE, r, p);
    }

    private static void power(ShapeBuilder b) {
        lit(b).circle(BASE, 8f, 8f, 7.3f);
        b.arcBand(DEEP, 8f, 8.5f, 4.3f, 2.7f, -52f, 232f);
        for (float a : new float[]{-52f, 232f}) {
            double r = Math.toRadians(a);
            b.circle(DEEP, 8f + (float) Math.cos(r) * 3.5f, 8.5f + (float) Math.sin(r) * 3.5f, 0.8f);
        }
        b.capsule(DEEP, 8f, 3.0f, 8f, 7.4f, 1.7f);
    }

    private static void move(ShapeBuilder b) {
        if (b.lineArt()) {
            // a cross of lines ending in open arrowheads
            b.capsule(SHADE, 1.4f, 8f, 14.6f, 8f, 1f);
            b.capsule(SHADE, 8f, 1.4f, 8f, 14.6f, 1f);
            for (int i = 0; i < 4; i++) {
                b.identity().rotate(90f * i, 8f, 8f);
                b.brush(BASE, 1f, 1f, 5.2f, 4.0f, 8f, 1.2f, 10.8f, 4.0f);
            }
            b.identity();
            return;
        }
        b.capsule(SHADE, 3.4f, 8f, 12.6f, 8f, 1.75f);
        b.capsule(SHADE, 8f, 3.4f, 8f, 12.6f, 1.75f);
        for (int i = 0; i < 4; i++) {
            b.identity().rotate(90f * i, 8f, 8f);
            lit(b).rpoly(BASE, 0.5f, 8f, 0.6f, 11.3f, 4.5f, 4.7f, 4.5f);
        }
        b.identity();
    }

    private static void folder(ShapeBuilder b) {
        b.rpoly(SHADE, 0.9f, 1.2f, 2.6f, 6.3f, 2.6f, 7.9f, 4.4f, 14.8f, 4.4f, 14.8f, 13.6f, 1.2f, 13.6f);
        lit(b, 8f, 10f).rpoly(BASE, 0.9f, 1.2f, 6.4f, 14.8f, 6.4f, 14.8f, 13.6f, 1.2f, 13.6f);
        b.brush(LIGHT, 0.8f, 0.2f, 2.6f, 7.6f, 13.4f, 7.6f);
    }

    private static void gear(ShapeBuilder b) {
        float[] p = new float[8 * 4 * 2];
        int o = 0;
        for (int i = 0; i < 8; i++) {
            float c = -90f + 45f * i;
            float[][] q = {{5.6f, c - 17f}, {7.5f, c - 9.5f}, {7.5f, c + 9.5f}, {5.6f, c + 17f}};
            for (float[] v : q) {
                double a = Math.toRadians(v[1]);
                p[o++] = 8f + (float) Math.cos(a) * v[0];
                p[o++] = 8f + (float) Math.sin(a) * v[0];
            }
        }
        lit(b).rpoly(BASE, 0.4f, p);
        b.circle(DEEP, 8f, 8f, 2.6f);
    }

    /** A small five-petal flower (the spinner next to the selected page). */
    private static void blossom(ShapeBuilder b) {
        for (int i = 0; i < 5; i++) b.identity().rotate(72f * i, 8f, 8f).ellipse(BASE, 8f, 4.5f, 2.7f, 3.9f);
        b.identity().circle(DEEP, 8f, 8f, 2.0f);
        b.circle(LIGHT, 8f, 8f, 0.9f);
    }

    /** A mouse with its left button lit (the attack button), and the scroll wheel. */
    private static void mouse(ShapeBuilder b) {
        lit(b, 8f, 8f).rrect(BASE, 3.8f, 1.2f, 8.4f, 13.6f, 4.2f);
        // the left button: the same body, cut to its top-left quarter
        b.clip(7.85f, 16f, 7.85f, 0f).clip(0f, 6.6f, 16f, 6.6f).rrect(LIGHT, 3.8f, 1.2f, 8.4f, 13.6f, 4.2f);
        b.rrect(DEEP, 7.15f, 2.9f, 1.7f, 2.8f, 0.85f);
        // two short ticks: the click
        b.capsule(GLINT, 2.3f, 2.4f, 0.9f, 1.3f, 1.0f);
        b.capsule(GLINT, 2.0f, 4.7f, 0.5f, 4.7f, 1.0f);
    }

    /** A bridge: two blocks and the one going down at the end, with the arrow of the placement. */
    private static void bridge(ShapeBuilder b) {
        lit(b, 2.7f, 12f).rrect(BASE, 0.6f, 10.2f, 4.2f, 4.2f, 0.8f);
        lit(b, 7.8f, 12f).rrect(BASE, 5.7f, 10.2f, 4.2f, 4.2f, 0.8f);
        b.rrect(LIGHT, 10.8f, 10.2f, 4.2f, 4.2f, 0.8f);
        // the placement's arc, over onto the end
        float[] arc = new float[24];
        for (int i = 0; i < 12; i++) {
            float t = i / 11f, u = 1f - t;
            arc[i * 2] = u * u * 4.6f + 2 * u * t * 8.6f + t * t * 12.9f;
            arc[i * 2 + 1] = u * u * 7.6f + 2 * u * t * -0.6f + t * t * 5.2f;
        }
        b.brush(SHADE, 1.2f, 1.0f, arc);
        b.rpoly(LIGHT, 0.35f, 10.9f, 5.2f, 14.9f, 5.2f, 12.9f, 8.4f);
    }

    // ------------------------------------------------------------------ combat

    /** A respawn anchor: lit top, the dark window and four charge pips (two lit). */
    private static void anchorBlock(ShapeBuilder b, float x, float y, float w, float h, boolean pips) {
        float r = Math.min(w, h) * 0.13f;
        lit(b, x + w / 2f, y + h / 2f).rrect(BASE, x, y, w, h, r);
        b.rpolyv(LIGHT, new float[]{r, r, 0f, 0f}, x, y, x + w, y, x + w, y + h * 0.23f, x, y + h * 0.23f);
        float wx = x + w * 0.2f, wy = y + h * 0.37f, ww = w * 0.6f, wh = h * 0.47f;
        b.rrect(DEEP, wx, wy, ww, wh, r * 0.7f);
        if (pips) {
            float pw = ww / 4f;
            for (int i = 0; i < 4; i++) b.rrect(i < 2 ? LIGHT : SHADE, wx + pw * i + pw * 0.22f, wy + wh * 0.58f, pw * 0.56f, wh * 0.26f, pw * 0.2f);
        }
    }

    private static void safeAnchor(ShapeBuilder b) {
        anchorBlock(b, 0.6f, 1.0f, 10.4f, 10.4f, false);
        b.translate(11.2f - 8f, 10.6f - 8.1f).scale(0.56f, 0.56f, 8f, 8.1f);
        lit(b);
        shieldPath(b).fill(LIGHT);
        b.identity();
    }

    private static void airAnchor(ShapeBuilder b) {
        anchorBlock(b, 1.4f, 8.0f, 13.2f, 7.2f, false);
        anchorBlock(b, 4.6f, 0.6f, 6.8f, 5.6f, false);
    }

    private static void drop(ShapeBuilder b) {
        lit(b, 8f, 10f).move(8f, 0.8f).cubic(9.6f, 3.6f, 13.4f, 7.2f, 13.4f, 10.2f).cubic(13.4f, 13.2f, 11.0f, 15.2f, 8f, 15.2f)
                .cubic(5.0f, 15.2f, 2.6f, 13.2f, 2.6f, 10.2f).cubic(2.6f, 7.2f, 6.4f, 3.6f, 8f, 0.8f).fill(BASE);
        b.brush(GLINT, 1.3f, 0.4f, 4.9f, 11.8f, 5.0f, 9.8f, 5.8f, 8.0f);
    }

    /** A four-point sparkle with a small one beside it. */
    private static void spark(ShapeBuilder b) {
        lit(b, 7.2f, 8.8f).rpolyv(BASE, new float[]{0.5f, 0.7f, 0.5f, 0.7f, 0.5f, 0.7f, 0.5f, 0.7f}, sparkle(7.2f, 8.8f, 7.0f, 1.9f));
        b.rpolyv(LIGHT, new float[]{0.3f, 0.4f, 0.3f, 0.4f, 0.3f, 0.4f, 0.3f, 0.4f}, sparkle(13.0f, 3.0f, 2.8f, 0.8f));
    }

    private static float[] sparkle(float cx, float cy, float ro, float ri) {
        float[] p = new float[16];
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(-90 + 45 * i);
            float r = i % 2 == 0 ? ro : ri;
            p[i * 2] = cx + (float) Math.cos(a) * r;
            p[i * 2 + 1] = cy + (float) Math.sin(a) * r;
        }
        return p;
    }

    private static void gapple(ShapeBuilder b) {
        int n = 48;
        float[] p = new float[n * 2];
        for (int i = 0; i < n; i++) {
            double t = Math.PI * 2 * i / n, sx = Math.sin(t), cy = Math.cos(t);
            double x = 8 + 5.7 * sx, y = 9.6 - 5.3 * cy * (cy > 0 ? 0.9 : 1.0);
            if (cy > 0 && Math.abs(sx) < 0.38) y += (0.38 - Math.abs(sx)) * 3.2;
            if (cy < 0 && Math.abs(sx) < 0.26) y -= (0.26 - Math.abs(sx)) * 1.8;
            p[i * 2] = (float) x;
            p[i * 2 + 1] = (float) y;
        }
        b.move(p[0], p[1]);
        for (int i = 1; i < n; i++) b.line(p[i * 2], p[i * 2 + 1]);
        lit(b, 8f, 9.6f).fill(BASE);
        b.capsule(DEEP, 8f, 5.6f, 8.6f, 2.0f, 1.2f);
        b.move(8.7f, 3.7f).quad(10.4f, 0.9f, 13.6f, 1.6f).quad(12.0f, 4.6f, 8.7f, 3.7f).fill(LIGHT);
        b.brush(GLINT, 1.3f, 0.4f, 3.7f, 11.2f, 3.8f, 9.2f, 4.7f, 7.6f);
    }

    /** Auto Pearl Crystal: an end crystal behind, an ender pearl in front. */
    private static void doublePop(ShapeBuilder b) {
        b.split(BASE, 10.6f, 12f, 10.6f, 0f).rpoly(LIGHT, 0.45f, 10.6f, 0.6f, 15.2f, 5.6f, 10.6f, 10.6f, 6.0f, 5.6f);
        lit(b, 5.8f, 10.2f).circle(BASE, 5.8f, 10.2f, 4.9f);
        b.shading().circle(SHADE, 5.8f, 10.5f, 3.0f);
        b.circle(DEEP, 5.8f, 10.7f, 1.6f);
        b.circle(GLINT, 4.0f, 8.3f, 0.8f);
    }

    private static void retreat(ShapeBuilder b) {
        lit(b, 9f, 8f).arcBand(BASE, 9.4f, 8f, 5.6f, 3.6f, -90f, 90f);
        lit(b, 9f, 8f).rrect(BASE, 6.0f, 2.4f, 3.6f, 2.0f, 0f);
        lit(b, 9f, 8f).rpolyv(BASE, new float[]{0f, 1f, 1f, 0f}, 9.6f, 11.6f, 2.8f, 11.6f, 2.8f, 13.6f, 9.6f, 13.6f);
        b.rpoly(LIGHT, 0.5f, 6.6f, -0.1f, 6.6f, 6.9f, 1.0f, 3.4f);
    }

    private static void totem(ShapeBuilder b) {
        b.rpoly(SHADE, 0.6f, 5.4f, 7.2f, 1.0f, 5.6f, 1.4f, 10.6f, 5.4f, 11.8f);
        b.rpoly(SHADE, 0.6f, 10.6f, 7.2f, 15.0f, 5.6f, 14.6f, 10.6f, 10.6f, 11.8f);
        lit(b, 8f, 11f).rrect(BASE, 5.2f, 7.0f, 5.6f, 7.8f, 1.0f);
        b.rrect(LIGHT, 4.7f, 1.0f, 6.6f, 5.6f, 1.5f);
        b.circle(DEEP, 6.75f, 3.9f, 0.8f);
        b.circle(DEEP, 9.25f, 3.9f, 0.8f);
        b.rrect(DEEP, 5.2f, 10.6f, 5.6f, 0.9f, 0.2f);
    }

    private static void web(ShapeBuilder b) {
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 4 * i;
            float cs = (float) Math.cos(a) * 7.3f, sn = (float) Math.sin(a) * 7.3f;
            b.capsule(SHADE, 8f - cs, 8f - sn, 8f + cs, 8f + sn, 1.1f);
        }
        b.band(BASE, ngon(8f, 8f, 6.0f, 8, 0f), ngon(8f, 8f, 4.8f, 8, 0f));
        b.band(LIGHT, ngon(8f, 8f, 3.2f, 8, 0f), ngon(8f, 8f, 2.1f, 8, 0f));
    }

    /** A key cap with a W on it. */
    private static void tap(ShapeBuilder b) {
        b.rrect(SHADE, 1.2f, 1.6f, 13.6f, 13.2f, 2.6f);
        lit(b, 8f, 7.2f).rrect(BASE, 2.6f, 2.2f, 10.8f, 9.8f, 2.0f);
        float[] w = {4.5f, 4.7f, 6.0f, 9.6f, 8f, 6.5f, 10.0f, 9.6f, 11.5f, 4.7f};
        for (int i = 0; i + 3 < w.length; i += 2) b.capsule(DEEP, w[i], w[i + 1], w[i + 2], w[i + 3], 1.35f);
    }

    private static void bot(ShapeBuilder b) {
        b.capsule(SHADE, 8f, 4.0f, 8f, 2.0f, 1.1f);
        b.circle(LIGHT, 8f, 1.6f, 1.25f);
        b.rrect(SHADE, 0.6f, 7.2f, 2.2f, 3.8f, 0.8f);
        b.rrect(SHADE, 13.2f, 7.2f, 2.2f, 3.8f, 0.8f);
        lit(b, 8f, 9f).rrect(BASE, 2.2f, 3.8f, 11.6f, 10.6f, 2.6f);
        b.rrect(DEEP, 3.8f, 6.0f, 8.4f, 4.8f, 2.1f);
        b.circle(GLINT, 6.1f, 8.4f, 1.1f);
        b.circle(GLINT, 9.9f, 8.4f, 1.1f);
        b.rrect(SHADE, 6.2f, 11.7f, 3.6f, 1.0f, 0.5f);
    }

    /** A cut gem with a sparkle: crystals that go faster. */
    private static void optimize(ShapeBuilder b) {
        b.split(SHADE, 8f, 16f, 8f, 5f).poly(BASE, 2.4f, 6.0f, 13.6f, 6.0f, 8f, 14.8f);
        b.poly(LIGHT, 2.4f, 6.0f, 5.0f, 2.6f, 6.6f, 6.0f);
        b.poly(GLINT, 5.0f, 2.6f, 11.0f, 2.6f, 9.4f, 6.0f, 6.6f, 6.0f);
        b.poly(BASE, 11.0f, 2.6f, 13.6f, 6.0f, 9.4f, 6.0f);
        b.rpolyv(LIGHT, new float[]{0.2f, 0.3f, 0.2f, 0.3f, 0.2f, 0.3f, 0.2f, 0.3f}, sparkle(13.6f, 11.6f, 2.6f, 0.7f));
    }

    private static void cursor(ShapeBuilder b) {
        lit(b, 7f, 8f).rpolyv(BASE, new float[]{0.6f, 0.6f, 0.2f, 0.4f, 0.4f, 0.2f, 0.6f},
                3.6f, 1.2f, 3.6f, 13.8f, 6.8f, 10.8f, 9.2f, 15.0f, 11.3f, 14.0f, 9.0f, 9.9f, 13.3f, 9.9f);
    }

    private static void jump(ShapeBuilder b) {
        b.rrect(SHADE, 1.2f, 13.0f, 13.6f, 2.0f, 1.0f);
        lit(b, 8f, 6f).rpolyv(BASE, new float[]{0.6f, 0.5f, 0f, 0.4f, 0.4f, 0f, 0.5f},
                8f, 0.8f, 13.4f, 6.4f, 9.3f, 6.4f, 9.3f, 11.3f, 6.7f, 11.3f, 6.7f, 6.4f, 2.6f, 6.4f);
    }

    private static void aura(ShapeBuilder b) {
        lit(b).circle(BASE, 8f, 8f, 2.4f);
        b.arcBand(LIGHT, 8f, 8f, 5.1f, 3.8f, 200f, 340f);
        b.arcBand(LIGHT, 8f, 8f, 5.1f, 3.8f, 20f, 160f);
        b.arcBand(SHADE, 8f, 8f, 7.7f, 6.4f, 250f, 380f);
        b.arcBand(SHADE, 8f, 8f, 7.7f, 6.4f, 70f, 200f);
    }

    private static void tag(ShapeBuilder b) {
        lit(b).rpoly(BASE, 0.9f, 1.4f, 1.4f, 8.4f, 1.4f, 14.6f, 7.6f, 7.6f, 14.6f, 1.4f, 8.4f);
        b.circle(DEEP, 5.0f, 5.0f, 1.45f);
        b.capsule(LIGHT, 7.4f, 10.4f, 10.4f, 7.4f, 1.2f);
    }

    /** A potion going into a hotbar slot. */
    private static void refill(ShapeBuilder b) {
        b.rrect(SHADE, 0.8f, 10.6f, 14.4f, 4.6f, 1.2f);
        b.rrect(DEEP, 5.6f, 11.4f, 4.8f, 3.0f, 0.6f);
        b.shading().rrect(DEEP, 1.6f, 11.4f, 3.2f, 3.0f, 0.6f);
        b.shading().rrect(DEEP, 11.2f, 11.4f, 3.2f, 3.0f, 0.6f);
        b.rrect(SHADE, 7.1f, 2.0f, 1.8f, 2.6f, 0.2f);
        lit(b, 8f, 7.6f).circle(BASE, 8f, 7.4f, 3.3f);
        b.rrect(LIGHT, 6.3f, 0.8f, 3.4f, 1.6f, 0.6f);
        b.brush(GLINT, 0.9f, 0.3f, 5.8f, 8.2f, 6.0f, 6.8f, 6.8f, 5.6f);
    }

    private static void reach(ShapeBuilder b) {
        b.rrect(SHADE, 0.8f, 3.4f, 2.1f, 9.2f, 1.05f);
        lit(b).rrect(BASE, 3.8f, 7.05f, 7.4f, 1.9f, 0.5f);
        b.rpoly(LIGHT, 0.5f, 15.3f, 8f, 9.6f, 2.9f, 9.6f, 13.1f);
    }

    private static void axe(ShapeBuilder b) {
        b.rotate(30f, 6f, 9f);
        b.capsule(SHADE, 6f, 15.6f, 6f, 1.7f, 1.9f);
        b.split(SHADE, 6.6f, 9f, 12.6f, 1f).move(5.6f, 1.6f).quad(8.6f, 1.6f, 11.8f, 0.4f).quad(13.6f, 4.6f, 11.8f, 8.8f)
                .quad(8.4f, 5.8f, 5.6f, 5.8f).fill(BASE);
        b.brush(LIGHT, 0.95f, 0.2f, 11.6f, 1.5f, 12.5f, 4.6f, 11.7f, 7.6f);
        b.identity();
    }

    /** A lock-on: four corner brackets round a target dot. */
    private static void trigger(ShapeBuilder b) {
        for (int i = 0; i < 4; i++) {
            b.identity().rotate(90f * i, 8f, 8f);
            b.rpoly(LIGHT, 0.5f, 1.2f, 1.2f, 6.0f, 1.2f, 6.0f, 3.0f, 3.0f, 3.0f, 3.0f, 6.0f, 1.2f, 6.0f);
        }
        b.identity();
        lit(b).circle(BASE, 8f, 8f, 2.9f);
        b.circle(GLINT, 8f, 8f, 1.0f);
    }

    private static void bucket(ShapeBuilder b) {
        b.arcBand(SHADE, 8f, 6.0f, 6.4f, 5.3f, 180f, 360f);
        lit(b, 8f, 10f).rpoly(BASE, 0.8f, 1.9f, 5.4f, 14.1f, 5.4f, 12.4f, 14.8f, 3.6f, 14.8f);
        b.ellipse(LIGHT, 8f, 5.7f, 5.4f, 1.55f);
        b.ellipse(GLINT, 6.2f, 5.5f, 1.6f, 0.5f);
    }

    private static void swap(ShapeBuilder b) {
        lit(b).rrect(BASE, 1.4f, 3.4f, 9.4f, 2.0f, 0.6f);
        lit(b).rpoly(BASE, 0.45f, 15.0f, 4.4f, 10.0f, 0.4f, 10.0f, 8.4f);
        b.rrect(LIGHT, 5.2f, 10.6f, 9.4f, 2.0f, 0.6f);
        b.rpoly(LIGHT, 0.45f, 1.0f, 11.6f, 6.0f, 7.6f, 6.0f, 15.6f);
    }

    /** A mace head hitting the ground. */
    private static void smash(ShapeBuilder b) {
        b.capsule(LIGHT, 13.6f, 1.4f, 8.8f, 6.2f, 1.7f);
        b.rotate(45f, 6.8f, 8.2f);
        b.split(SHADE, 6.8f, 14f, 6.8f, 2f).rrect(BASE, 3.6f, 6.0f, 6.4f, 4.4f, 0.7f);
        b.identity();
        b.rrect(SHADE, 0.6f, 14.2f, 14.8f, 1.4f, 0.7f);
        b.capsule(GLINT, 2.4f, 12.0f, 0.9f, 10.6f, 1.1f);
        b.capsule(GLINT, 11.4f, 12.0f, 13.0f, 10.8f, 1.1f);
        b.capsule(GLINT, 12.0f, 13.6f, 14.2f, 13.4f, 1.0f);
    }

    private static void pearl(ShapeBuilder b) {
        lit(b).circle(BASE, 8f, 8f, 6.9f);
        b.shading().circle(SHADE, 8f, 8.5f, 4.3f);
        b.circle(DEEP, 8f, 8.8f, 2.3f);
        b.ellipse(GLINT, 5.3f, 4.9f, 1.4f, 0.95f);
    }

    /** A shield with a crack through it. */
    private static void stun(ShapeBuilder b) {
        lit(b);
        shieldPath(b).fill(BASE);
        float[] c = {8.6f, 1.8f, 6.6f, 6.2f, 9.7f, 8.5f, 7.2f, 13.6f};
        for (int i = 0; i + 3 < c.length; i += 2) b.capsule(DEEP, c[i], c[i + 1], c[i + 2], c[i + 3], 1.3f);
    }

    // ------------------------------------------------------------------ movement and player

    private static void wings(ShapeBuilder b) {
        for (int side = 0; side < 2; side++) {
            b.identity();
            lit(b);
            if (side == 1) b.mirror(8f);
            b.move(7.5f, 1.4f).cubic(5.0f, 0.8f, 2.0f, 1.6f, 0.9f, 4.4f).cubic(0.3f, 8.2f, 1.1f, 12.0f, 2.9f, 15.2f)
                    .cubic(3.9f, 11.6f, 5.6f, 8.6f, 7.5f, 6.4f).fill(side == 0 ? BASE : LIGHT);
            b.brush(DEEP, 0.75f, 0.15f, 6.2f, 3.0f, 3.4f, 4.2f, 2.4f, 8.2f);
            b.brush(DEEP, 0.7f, 0.15f, 6.0f, 6.0f, 4.0f, 8.4f, 3.2f, 11.6f);
        }
        b.identity();
    }

    /** Standing at a ledge without stepping off. */
    private static void edge(ShapeBuilder b) {
        lit(b, 5f, 12f).rpolyv(BASE, new float[]{0.6f, 0.6f, 0.6f, 0.6f}, 0.8f, 9.0f, 9.6f, 9.0f, 9.6f, 15.2f, 0.8f, 15.2f);
        b.circle(LIGHT, 5.2f, 2.2f, 1.6f);
        b.capsule(LIGHT, 5.2f, 4.4f, 5.2f, 6.4f, 1.7f);
        b.capsule(LIGHT, 5.2f, 6.6f, 4.0f, 8.4f, 1.3f);
        b.capsule(LIGHT, 5.2f, 6.6f, 6.4f, 8.4f, 1.3f);
        b.rrect(SHADE, 11.6f, 1.6f, 1.4f, 2.6f, 0.7f);
        b.rrect(SHADE, 11.6f, 5.6f, 1.4f, 2.6f, 0.7f);
    }

    private static void chevrons(ShapeBuilder b) {
        b.rpoly(SHADE, 0.55f, 1.2f, 2.6f, 5.2f, 2.6f, 9.8f, 8f, 5.2f, 13.4f, 1.2f, 13.4f, 5.8f, 8f);
        lit(b, 10f, 8f).rpoly(BASE, 0.55f, 6.6f, 2.6f, 10.6f, 2.6f, 15.2f, 8f, 10.6f, 13.4f, 6.6f, 13.4f, 11.2f, 8f);
    }

    private static void food(ShapeBuilder b) {
        b.capsule(LIGHT, 8.6f, 9.0f, 12.4f, 12.8f, 1.7f);
        b.circle(LIGHT, 13.3f, 11.8f, 1.35f);
        b.circle(LIGHT, 11.5f, 13.7f, 1.35f);
        lit(b, 6.4f, 6.6f);
        b.rotate(-42f, 6.4f, 6.6f).ellipse(BASE, 6.4f, 6.6f, 5.2f, 3.9f);
        b.identity();
        b.brush(GLINT, 1.2f, 0.4f, 3.4f, 7.4f, 4.0f, 5.0f, 5.8f, 3.2f);
    }

    private static void pickaxe(ShapeBuilder b) {
        b.capsule(SHADE, 2.4f, 14.6f, 11.6f, 5.4f, 1.8f);
        lit(b, 12f, 4f).earc(8.4f, 8.6f, 7.2f, 7.2f, -104f, 14f).earc(8.4f, 8.6f, 4.8f, 4.8f, -4f, -86f).fill(BASE);
        b.brush(LIGHT, 0.8f, 0.2f, 9.2f, 2.0f, 12.6f, 2.9f, 14.6f, 5.6f);
    }

    // ------------------------------------------------------------------ render

    private static void chest(ShapeBuilder b) {
        lit(b, 8f, 9f).rpolyv(BASE, new float[]{0f, 0f, 1.3f, 1.3f}, 1.2f, 7.2f, 14.8f, 7.2f, 14.8f, 14.4f, 1.2f, 14.4f);
        b.rpolyv(LIGHT, new float[]{1.6f, 1.6f, 0f, 0f}, 1.2f, 2.2f, 14.8f, 2.2f, 14.8f, 6.6f, 1.2f, 6.6f);
        b.rrect(DEEP, 1.2f, 6.6f, 13.6f, 1.0f, 0f);
        b.rrect(GLINT, 6.9f, 5.2f, 2.2f, 3.8f, 0.6f);
        b.rrect(DEEP, 7.6f, 7.0f, 0.8f, 1.2f, 0.3f);
    }

    private static void cube(ShapeBuilder b) {
        b.rpolyv(BASE, new float[]{0.6f, 0f, 0f, 0.6f}, 1.8f, 4.9f, 8f, 8.4f, 8f, 15.2f, 1.8f, 11.6f);
        b.rpolyv(SHADE, new float[]{0f, 0.6f, 0.6f, 0.6f}, 8f, 8.4f, 14.2f, 4.9f, 14.2f, 11.6f, 8f, 15.2f);
        b.rpolyv(LIGHT, new float[]{0.7f, 0.6f, 0f, 0.6f}, 8f, 1.4f, 14.2f, 4.9f, 8f, 8.4f, 1.8f, 4.9f);
    }

    private static void target(ShapeBuilder b) {
        lit(b).circle(BASE, 8f, 8f, 7.2f);
        b.shading().circle(DEEP, 8f, 8f, 5.5f);
        lit(b).circle(BASE, 8f, 8f, 3.9f);
        b.shading().circle(DEEP, 8f, 8f, 2.3f);
        b.circle(LIGHT, 8f, 8f, 1.1f);
    }

    /** Base Finder: a house with a magnifying glass over its corner. */
    private static void house(ShapeBuilder b) {
        lit(b, 7f, 8f).rpolyv(BASE, new float[]{0.6f, 0.6f, 0f, 0.8f, 0.8f, 0f, 0.6f},
                7.2f, 1.0f, 13.8f, 7.0f, 12.2f, 7.0f, 12.2f, 13.8f, 2.2f, 13.8f, 2.2f, 7.0f, 0.6f, 7.0f);
        b.rpolyv(DEEP, new float[]{1.5f, 1.5f, 0f, 0f}, 5.4f, 9.2f, 8.4f, 9.2f, 8.4f, 13.8f, 5.4f, 13.8f);
        b.circle(DEEP, 11.6f, 11.4f, 2.3f);
        b.ring(LIGHT, 11.6f, 11.4f, 3.5f, 2.2f);
        b.capsule(LIGHT, 13.9f, 13.8f, 15.2f, 15.1f, 1.7f);
    }

    private static void ghost(ShapeBuilder b) {
        lit(b).move(2.2f, 14.6f).line(2.2f, 7.4f).earc(8f, 7.4f, 5.8f, 5.8f, 180f, 360f).line(13.8f, 14.6f)
                .line(11.9f, 12.8f).line(10.0f, 14.6f).line(8f, 12.8f).line(6.0f, 14.6f).line(4.1f, 12.8f).fill(BASE);
        b.ellipse(DEEP, 6.0f, 7.8f, 1.05f, 1.45f);
        b.ellipse(DEEP, 10.0f, 7.8f, 1.05f, 1.45f);
    }

    private static void sun(ShapeBuilder b) {
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
            b.capsule(LIGHT, 8f + cs * 5.5f, 8f + sn * 5.5f, 8f + cs * 7.3f, 8f + sn * 7.3f, 1.5f);
        }
        lit(b).circle(BASE, 8f, 8f, 4.1f);
    }

    private static void tracers(ShapeBuilder b) {
        float ox = 2.6f, oy = 13.4f;
        float[] t = {13.0f, 2.6f, 14.0f, 8.8f, 7.4f, 1.6f};
        for (int i = 0; i < t.length; i += 2) b.capsule(SHADE, ox, oy, t[i], t[i + 1], 1.0f);
        for (int i = 0; i < t.length; i += 2) lit(b, t[i], t[i + 1]).circle(BASE, t[i], t[i + 1], 1.7f);
        b.circle(LIGHT, ox, oy, 2.1f);
    }

    // ------------------------------------------------------------------ client and HUD

    /** The module list: bars getting shorter, right aligned. */
    private static void list(ShapeBuilder b) {
        b.rrect(LIGHT, 2.4f, 2.0f, 11.8f, 2.8f, 1.0f);
        lit(b).rrect(BASE, 5.0f, 6.6f, 9.2f, 2.8f, 1.0f);
        b.rrect(SHADE, 8.0f, 11.2f, 6.2f, 2.8f, 1.0f);
        b.rrect(GLINT, 14.6f, 2.0f, 1.0f, 12.0f, 0.5f);
    }

    private static void sliders(ShapeBuilder b) {
        b.rrect(DEEP, 1.4f, 3.9f, 13.2f, 1.8f, 0.9f);
        b.rrect(DEEP, 1.4f, 10.3f, 13.2f, 1.8f, 0.9f);
        b.rrect(BASE, 1.4f, 3.9f, 4.4f, 1.8f, 0.9f);
        b.rrect(BASE, 1.4f, 10.3f, 9.6f, 1.8f, 0.9f);
        lit(b, 5.2f, 4.8f).circle(LIGHT, 5.2f, 4.8f, 2.4f);
        lit(b, 10.8f, 11.2f).circle(LIGHT, 10.8f, 11.2f, 2.4f);
    }

    /** A hooded cloak with a shadowed face. */
    private static void cloak(ShapeBuilder b) {
        lit(b).move(8f, 1.0f).cubic(12.6f, 1.2f, 14.0f, 6.0f, 14.2f, 9.0f).line(15.0f, 15.0f).line(1.0f, 15.0f).line(1.8f, 9.0f)
                .cubic(2.0f, 6.0f, 3.4f, 1.2f, 8f, 1.0f).fill(BASE);
        b.ellipse(DEEP, 8f, 7.5f, 3.2f, 3.7f);
        b.ellipse(GLINT, 6.8f, 7.7f, 0.6f, 0.8f);
        b.ellipse(GLINT, 9.2f, 7.7f, 0.6f, 0.8f);
        b.brush(SHADE, 0.9f, 0.2f, 8f, 11.8f, 8f, 14.6f);
    }

    private static void monitor(ShapeBuilder b) {
        b.rpoly(SHADE, 0.4f, 6.6f, 11.0f, 9.4f, 11.0f, 10.0f, 13.6f, 6.0f, 13.6f);
        b.rrect(SHADE, 3.8f, 13.3f, 8.4f, 1.6f, 0.8f);
        lit(b, 8f, 6.6f).rrect(BASE, 1.0f, 1.8f, 14.0f, 9.8f, 1.5f);
        b.rrect(DEEP, 2.4f, 3.2f, 11.2f, 7.0f, 0.7f);
        b.rrect(LIGHT, 3.4f, 4.2f, 4.6f, 1.3f, 0.5f);
        b.rrect(SHADE, 3.4f, 6.3f, 3.0f, 1.3f, 0.5f);
    }

    private static void bell(ShapeBuilder b) {
        b.capsule(SHADE, 8f, 0.9f, 8f, 2.2f, 1.6f);
        b.circle(LIGHT, 8f, 14.0f, 1.7f);
        lit(b).move(8f, 1.8f).cubic(11.8f, 1.8f, 12.6f, 4.9f, 12.6f, 8.0f).line(12.6f, 10.2f).line(14.2f, 12.2f).line(1.8f, 12.2f)
                .line(3.4f, 10.2f).line(3.4f, 8.0f).cubic(3.4f, 4.9f, 4.2f, 1.8f, 8f, 1.8f).fill(BASE);
        b.rrect(SHADE, 1.2f, 11.5f, 13.6f, 1.6f, 0.8f);
        b.brush(GLINT, 1.0f, 0.3f, 5.0f, 9.6f, 5.2f, 6.2f, 6.2f, 4.1f);
    }

    /** Diagnostics: a heartbeat line on a panel. */
    private static void pulse(ShapeBuilder b) {
        lit(b).rrect(BASE, 1.0f, 1.6f, 14.0f, 12.8f, 3.0f);
        float[] e = {2.6f, 8.6f, 5.2f, 8.6f, 6.5f, 5.0f, 8.1f, 12.0f, 9.6f, 3.9f, 10.9f, 8.6f, 13.4f, 8.6f};
        for (int i = 0; i + 3 < e.length; i += 2) b.capsule(DEEP, e[i], e[i + 1], e[i + 2], e[i + 3], 1.4f);
    }

    private static void layout(ShapeBuilder b) {
        lit(b).rrect(BASE, 1.0f, 1.8f, 14.0f, 12.4f, 1.7f);
        b.rrect(DEEP, 2.4f, 5.0f, 3.8f, 7.8f, 0.6f);
        b.rrect(DEEP, 7.4f, 5.0f, 6.2f, 3.3f, 0.6f);
        b.rrect(DEEP, 7.4f, 9.5f, 6.2f, 3.3f, 0.6f);
        b.circle(LIGHT, 3.1f, 3.4f, 0.65f);
        b.circle(LIGHT, 4.9f, 3.4f, 0.65f);
    }

    private static void gauge(ShapeBuilder b) {
        b.arcBand(SHADE, 8f, 10.6f, 7.1f, 4.7f, 180f, 360f);
        b.circle(SHADE, 8f + 5.9f, 10.6f, 1.2f);
        b.arcBand(BASE, 8f, 10.6f, 7.1f, 4.7f, 180f, 292f);
        b.circle(BASE, 8f - 5.9f, 10.6f, 1.2f);
        b.capsule(LIGHT, 8f, 10.6f, 11.4f, 5.4f, 1.5f);
        b.circle(LIGHT, 8f, 10.6f, 1.9f);
    }
}
