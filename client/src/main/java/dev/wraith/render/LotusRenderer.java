package dev.wraith.render;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import dev.wraith.render.vector.Part;
import dev.wraith.render.vector.ShapeBuilder;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

/**
 * Draws the {@link Lotus}: flat, one colour (your theme's, changing with it, unless "Logo colour" is
 * set to Void purple), with hairline seams between the petals. The menu logo plays the full opening; once
 * it's open it's drawn from a cached shape that only breathes, and the HUD mark is cached too.
 */
public final class LotusRenderer {
    /** The Void theme's violet and its glow. */
    public static final int VOID_PETAL = 0xFFA98BFF, VOID_GLOW = 0xFFC4A8FF;

    private static final ShapeBuilder B = new ShapeBuilder();
    private static List<Part> openCache;
    private static Lotus.Form openForm;
    private static int openColor;
    private static float openGap = -1f;

    private LotusRenderer() {}

    private static boolean themed() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s != null && s.logoColor.is("Theme");
    }

    /** The model's form for the mark (called before each drawing). */
    private static void sync() { Lotus.use(Lotus.forModel(dev.wraith.model.Models.current())); }

    /** The mark's colour: your theme's (or Void purple), in the active model's shade of it. */
    public static int petalColor(Theme t) {
        int base = themed() ? t.accent | 0xFF000000 : VOID_PETAL;
        return dev.wraith.model.ModelLook.shade(base, dev.wraith.model.Models.current());
    }

    public static int glowColor(Theme t) {
        int base = themed() ? t.glow | 0xFF000000 : VOID_GLOW;
        return dev.wraith.model.ModelLook.shade(base, dev.wraith.model.Models.current());
    }

    /** A given model's colour for the mark (the picker shows all four in your theme). */
    public static int petalColor(Theme t, dev.wraith.model.Model m) {
        int base = themed() ? t.accent | 0xFF000000 : VOID_PETAL;
        return dev.wraith.model.ModelLook.shade(base, m);
    }

    public static int glowColor(Theme t, dev.wraith.model.Model m) {
        int base = themed() ? t.glow | 0xFF000000 : VOID_GLOW;
        return dev.wraith.model.ModelLook.shade(base, m);
    }

    /** Seam width for a flower drawn at {@code k}: a hairline, never under about a pixel. */
    private static float gap(float k) { return Math.max(0.032f * k, 1.8f * Render2D.px()); }

    /** The open flower at unit scale (seams relative to {@code k}), rebuilt only when that changes. */
    private static List<Part> open(float k, int color) {
        float g = gap(k) / k;
        if (openCache == null || openColor != color || openForm != Lotus.form() || Math.abs(openGap - g) > 1e-4f) {
            ShapeBuilder b = new ShapeBuilder();
            Lotus.still(b, 0f, 0f, 1f, color, g, 0f);
            openCache = b.build().parts;
            openColor = color;
            openForm = Lotus.form();
            openGap = g;
        }
        return openCache;
    }

    /**
     * The menu logo, {@code t} seconds (at animation speed 1) after the menu opened. Before
     * {@link Lotus#END} it's the full opening; after that, the open flower breathing.
     */
    public static void opening(DrawContext ctx, float cx, float baseY, float scale, float t, Theme th) {
        sync();
        int petal = petalColor(th), glow = glowColor(th);
        float size = Math.min(1.2f, Lotus.size(t));
        float flash = t > Lotus.FLASH ? (float) Math.exp(-(t - Lotus.FLASH) * 3.2f) : 0f;
        float bloom = Lotus.clamp01((t - Lotus.BLOOM) / 0.5f);
        float halo = (0.05f + 0.07f * bloom + 0.30f * flash) * Math.min(1f, size);
        if (halo > 0.005f) {
            float k = scale * Math.max(size, 0.4f);
            GlowRenderer.glow(ctx, cx - k * 0.55f, baseY - k * 0.75f, k * 1.1f, k * 0.95f, k * 0.45f, k * (0.6f + 0.5f * flash), ColorUtil.withAlpha(glow, halo));
        }
        if (t >= Lotus.END) {
            LotusGlow.bloom(ctx, dev.wraith.model.Models.current(), cx, baseY, scale, t, LotusGlow.Ink.of(petal, glow));
            return;
        }
        B.clear();
        Lotus.scene(B, cx, baseY, scale, t, petal, glow, gap(scale), false); // rays, echoes, loose petals, shockwaves
        Render2D.parts(ctx, B.parts(), 0f, 0f, 1f, null);
        // the flower itself, edge-lit, in the model's shade
        LotusGlow.bloom(ctx, dev.wraith.model.Models.current(), cx, baseY, scale, t, LotusGlow.Ink.of(petal, glow));
    }

    /** The open flower, still (the HUD watermark). Cached. */
    public static void still(DrawContext ctx, float cx, float baseY, float scale, Theme th) {
        sync();
        Render2D.parts(ctx, open(scale, petalColor(th)), cx, baseY, scale, null);
    }

    /** A closed pod, breathing (empty pages: something still to come). */
    public static void pod(DrawContext ctx, float cx, float baseY, float scale, Theme th, float time, float alpha) {
        sync();
        B.clear();
        Lotus.pod(B, cx, baseY, scale, petalColor(th), gap(scale), time);
        Render2D.pushAlpha(alpha);
        Render2D.parts(ctx, B.parts(), 0f, 0f, 1f, null);
        Render2D.popAlpha();
    }

    /** A given model's flower, open and gently swaying, edge-lit in the theme's shades for that model (the model picker). */
    public static void glow(DrawContext ctx, dev.wraith.model.Model m, float cx, float baseY, float scale, Theme t, float time, float alpha) {
        Render2D.pushAlpha(alpha);
        LotusGlow.still(ctx, m, cx, baseY, scale, LotusGlow.ink(t, m), time, 0f);
        Render2D.popAlpha();
    }

    /** A given model's flower, open and gently swaying, in one colour. */
    public static void model(DrawContext ctx, dev.wraith.model.Model m, float cx, float baseY, float scale, int color, float time) {
        Lotus.Form keep = Lotus.form();
        Lotus.use(Lotus.forModel(m));
        B.clear();
        Lotus.still(B, cx, baseY, scale, color, gap(scale), time);
        Render2D.parts(ctx, B.parts(), 0f, 0f, 1f, null);
        Lotus.use(keep);
    }
}
