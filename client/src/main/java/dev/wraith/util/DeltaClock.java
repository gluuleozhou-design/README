package dev.wraith.util;

/** Measures time between frames for one render root (HUD, a screen, ...). */
public final class DeltaClock {
    private long last = -1L;

    /** @return seconds since the previous call, clamped to a sane range. */
    public float tick() {
        long now = System.nanoTime();
        if (last < 0L) {
            last = now;
            return 1f / 60f;
        }
        float dt = (now - last) / 1_000_000_000f;
        last = now;
        return MathUtil.clamp(dt, 0f, 0.1f);
    }
}
