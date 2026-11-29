package dev.wraith.animation;

/**
 * A time-based tween between two values. Reading {@link #get()} is cheap and allocation free,
 * so animations can be polled every frame.
 */
public final class Animation {
    private float from;
    private float to;
    private long start;
    private float duration;
    private Ease ease;

    public Animation(float initial, float durationMs, Ease ease) {
        this.from = initial;
        this.to = initial;
        this.duration = durationMs;
        this.ease = ease;
    }

    public float get() {
        if (from == to) return to;
        float dur = Animations.scaled(duration);
        if (dur <= 1f) {
            from = to;
            return to;
        }
        float p = (System.nanoTime() - start) / 1_000_000f / dur;
        if (p >= 1f) {
            from = to;
            return to;
        }
        return from + (to - from) * ease.apply(p);
    }

    /** Linear 0-1 progress of the current run (1 when idle). */
    public float progress() {
        if (from == to) return 1f;
        float dur = Animations.scaled(duration);
        if (dur <= 1f) return 1f;
        return Math.min(1f, (System.nanoTime() - start) / 1_000_000f / dur);
    }

    public void animateTo(float target) {
        if (target == to) return;
        from = get();
        to = target;
        start = System.nanoTime();
    }

    public void animateTo(float target, float durationMs, Ease ease) {
        this.duration = durationMs;
        this.ease = ease;
        animateTo(target);
    }

    /** Restarts from an explicit value, even if the target is unchanged. */
    public void play(float fromValue, float target) {
        from = fromValue;
        to = target;
        start = System.nanoTime();
    }

    public void set(float v) {
        from = v;
        to = v;
    }

    public float getTarget() { return to; }

    public boolean isDone() { return get() == to; }
}
