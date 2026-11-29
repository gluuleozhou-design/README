package dev.wraith.util;

/** ARGB colour helpers. Every colour in Wraith is a packed 0xAARRGGBB int. */
public final class ColorUtil {
    private ColorUtil() {}

    public static int alpha(int c) { return (c >>> 24) & 0xFF; }
    public static int red(int c) { return (c >> 16) & 0xFF; }
    public static int green(int c) { return (c >> 8) & 0xFF; }
    public static int blue(int c) { return c & 0xFF; }

    public static int argb(int a, int r, int g, int b) {
        return (clamp(a) << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int clamp(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    public static int withAlpha(int c, int a) { return (c & 0x00FFFFFF) | (clamp(a) << 24); }

    public static int withAlpha(int c, float a) { return withAlpha(c, Math.round(a * 255f)); }

    /** Multiplies the existing alpha channel by {@code f}. */
    public static int mulAlpha(int c, float f) {
        if (f >= 1f) return c;
        if (f <= 0f) return c & 0x00FFFFFF;
        return withAlpha(c, Math.round(alpha(c) * f));
    }

    public static int lerp(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        return argb(
                Math.round(alpha(a) + (alpha(b) - alpha(a)) * t),
                Math.round(red(a) + (red(b) - red(a)) * t),
                Math.round(green(a) + (green(b) - green(a)) * t),
                Math.round(blue(a) + (blue(b) - blue(a)) * t));
    }

    /** Moves the RGB channels toward white, keeping alpha. */
    public static int brighten(int c, float amount) {
        return withAlpha(lerp(c | 0xFF000000, 0xFFFFFFFF, amount), alpha(c));
    }

    /** Moves the RGB channels toward black, keeping alpha. */
    public static int darken(int c, float amount) {
        return withAlpha(lerp(c | 0xFF000000, 0xFF000000, amount), alpha(c));
    }

    /** @return {hue 0-1, saturation 0-1, value 0-1} */
    public static float[] toHsv(int c) {
        float r = red(c) / 255f, g = green(c) / 255f, b = blue(c) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float d = max - min;
        float h = 0f;
        if (d > 0.00001f) {
            if (max == r) h = ((g - b) / d) % 6f;
            else if (max == g) h = (b - r) / d + 2f;
            else h = (r - g) / d + 4f;
            h /= 6f;
            if (h < 0f) h += 1f;
        }
        float s = max <= 0f ? 0f : d / max;
        return new float[]{h, s, max};
    }

    public static int fromHsv(float h, float s, float v, int alpha) {
        h = ((h % 1f) + 1f) % 1f;
        float c = v * s;
        float x = c * (1f - Math.abs((h * 6f) % 2f - 1f));
        float m = v - c;
        float r, g, b;
        int sector = (int) (h * 6f);
        switch (sector) {
            case 0 -> { r = c; g = x; b = 0; }
            case 1 -> { r = x; g = c; b = 0; }
            case 2 -> { r = 0; g = c; b = x; }
            case 3 -> { r = 0; g = x; b = c; }
            case 4 -> { r = x; g = 0; b = c; }
            default -> { r = c; g = 0; b = x; }
        }
        return argb(alpha, Math.round((r + m) * 255f), Math.round((g + m) * 255f), Math.round((b + m) * 255f));
    }

    public static String toHex(int c, boolean withAlpha) {
        return withAlpha ? String.format("#%08X", c) : String.format("#%06X", c & 0xFFFFFF);
    }

    public static int parseHex(String s, int fallback) {
        try {
            String h = s.trim();
            if (h.startsWith("#")) h = h.substring(1);
            long v = Long.parseLong(h, 16);
            if (h.length() <= 6) v |= 0xFF000000L;
            return (int) v;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** The same hue with its saturation scaled by {@code k} (capped at full). */
    public static int saturate(int argb, float k) {
        float[] hsv = toHsv(argb);
        return fromHsv(hsv[0], Math.min(1f, hsv[1] * k), hsv[2], alpha(argb));
    }
}
