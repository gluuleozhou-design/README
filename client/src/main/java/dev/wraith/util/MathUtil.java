package dev.wraith.util;

public final class MathUtil {
    private MathUtil() {}

    public static float clamp(float v, float min, float max) { return v < min ? min : Math.min(v, max); }

    public static double clamp(double v, double min, double max) { return v < min ? min : Math.min(v, max); }

    public static int clamp(int v, int min, int max) { return v < min ? min : Math.min(v, max); }

    public static float clamp01(float v) { return clamp(v, 0f, 1f); }

    public static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Frame-rate independent exponential approach. */
    public static float approach(float current, float target, float rate, float dt) {
        float next = current + (target - current) * (1f - (float) Math.exp(-rate * dt));
        return Math.abs(target - next) < 0.0005f ? target : next;
    }

    public static float smoothstep(float t) {
        t = clamp01(t);
        return t * t * (3f - 2f * t);
    }

    public static boolean inside(double px, double py, float x, float y, float w, float h) {
        return px >= x && py >= y && px < x + w && py < y + h;
    }
}
