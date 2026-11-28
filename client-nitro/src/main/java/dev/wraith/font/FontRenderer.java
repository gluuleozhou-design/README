package dev.wraith.font;

import dev.wraith.render.Render2D;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

/**
 * The only place Wraith draws text. Coordinates are floats; vertical positions refer to the
 * top of capital letters so layout maths never has to think about ascenders.
 */
public final class FontRenderer {
    private static final Map<String, String> TRIM_CACHE = new HashMap<>();
    private static boolean warnedBatch;

    private FontRenderer() {}

    /** Draws with the top of capitals at {@code y}. @return the advance width. */
    public static float draw(DrawContext ctx, String s, float x, float y, int color, FontStyle st) {
        if (s == null || s.isEmpty()) return 0f;
        if (Render2D.inBatch()) {
            // Text inside a geometry batch would end the batch's buffer mid-draw.
            if (!warnedBatch) {
                warnedBatch = true;
                dev.wraith.util.Log.warn("Text drawn inside a geometry batch was skipped: \"{}\"", s);
            }
            return FontManager.width(s, st);
        }
        int c = Render2D.apply(color);
        if (ColorUtil.alpha(c) < 8) return FontManager.width(s, st); // vanilla treats alpha < 4 as opaque
        FontManager.Metrics m = FontManager.metrics(st);
        float scale = FontManager.fallbackScale(st);
        MatrixStack ms = ctx.getMatrices();
        ms.push();
        float px = snapX(ms, x);
        float py = snapY(ms, y - m.capTop() * scale);
        ms.translate(px, py, 0f);
        if (scale != 1f) ms.scale(scale, scale, 1f);
        ctx.drawText(MinecraftClient.getInstance().textRenderer, FontManager.text(s, st), 0, 0, c, false);
        ms.pop();
        return FontManager.width(s, st);
    }

    /** Draws vertically centred on {@code cy}. */
    public static float drawV(DrawContext ctx, String s, float x, float cy, int color, FontStyle st) {
        return draw(ctx, s, x, cy - capHeight(st) / 2f, color, st);
    }

    public static void drawCentered(DrawContext ctx, String s, float cx, float cy, int color, FontStyle st) {
        drawV(ctx, s, cx - width(s, st) / 2f, cy, color, st);
    }

    public static void drawRight(DrawContext ctx, String s, float right, float cy, int color, FontStyle st) {
        drawV(ctx, s, right - width(s, st), cy, color, st);
    }

    /** Letter-spaced text, one glyph at a time. */
    public static float drawSpaced(DrawContext ctx, String s, float x, float cy, float spacing, int color, FontStyle st) {
        float cx = x;
        for (int i = 0; i < s.length(); i++) {
            String ch = String.valueOf(s.charAt(i));
            drawV(ctx, ch, cx, cy, color, st);
            cx += width(ch, st) + spacing;
        }
        return cx - x - spacing;
    }

    /**
     * Letter-spaced text with a travelling highlight. {@code phase} 0-1 moves the highlight
     * across the word; values outside that range leave the word in {@code base}.
     */
    public static float drawShimmer(DrawContext ctx, String s, float x, float cy, float spacing, int base, int highlight,
                                    float phase, FontStyle st) {
        float total = widthSpaced(s, spacing, st);
        float cx = x;
        for (int i = 0; i < s.length(); i++) {
            String ch = String.valueOf(s.charAt(i));
            float w = width(ch, st);
            float center = total <= 0 ? 0 : (cx - x + w / 2f) / total;
            float d = Math.abs(center - (phase * 1.6f - 0.3f));
            float t = Math.max(0f, 1f - d / 0.28f);
            t = t * t * (3f - 2f * t);
            float grad = 0.35f * center;
            drawV(ctx, ch, cx, cy, ColorUtil.lerp(ColorUtil.lerp(base, highlight, grad), highlight, t), st);
            cx += w + spacing;
        }
        return cx - x - spacing;
    }

    public static float width(String s, FontStyle st) { return FontManager.width(s, st); }

    public static float widthSpaced(String s, float spacing, FontStyle st) {
        float w = 0f;
        for (int i = 0; i < s.length(); i++) w += width(String.valueOf(s.charAt(i)), st);
        return w + spacing * Math.max(0, s.length() - 1);
    }

    public static float capHeight(FontStyle st) {
        return FontManager.metrics(st).capHeight() * FontManager.fallbackScale(st);
    }

    /** Shortens {@code s} with an ellipsis so it fits in {@code maxWidth}. */
    public static String trim(String s, float maxWidth, FontStyle st) {
        if (width(s, st) <= maxWidth) return s;
        String key = st.ordinal() + "|" + (int) maxWidth + "|" + FontManager.usingCustom() + "|" + s;
        String cached = TRIM_CACHE.get(key);
        if (cached != null) return cached;
        if (TRIM_CACHE.size() > 1024) TRIM_CACHE.clear();
        String ell = "\u2026";
        float ellW = width(ell, st);
        int end = s.length();
        while (end > 0 && width(s.substring(0, end), st) + ellW > maxWidth) end--;
        String result = s.substring(0, end).stripTrailing() + ell;
        TRIM_CACHE.put(key, result);
        return result;
    }

    // Snap the glyph origin to the physical pixel grid so baked glyphs map 1:1 to screen pixels.
    private static float snapX(MatrixStack ms, float x) {
        Matrix4f m = ms.peek().getPositionMatrix();
        float s = m.m00();
        if (s <= 0f || m.m10() != 0f) return x;
        float gs = (float) MinecraftClient.getInstance().getWindow().getScaleFactor();
        float screen = x * s + m.m30();
        return (Math.round(screen * gs) / gs - m.m30()) / s;
    }

    private static float snapY(MatrixStack ms, float y) {
        Matrix4f m = ms.peek().getPositionMatrix();
        float s = m.m11();
        if (s <= 0f || m.m01() != 0f) return y;
        float gs = (float) MinecraftClient.getInstance().getWindow().getScaleFactor();
        float screen = y * s + m.m31();
        return (Math.round(screen * gs) / gs - m.m31()) / s;
    }
}
