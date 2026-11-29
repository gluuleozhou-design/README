package dev.wraith.animation;

import dev.wraith.util.MathUtil;

/** Frame-rate independent follower, used for hover states, scrolling and positions. */
public final class Smooth {
    private float value;
    private float target;
    private final float rate;

    public Smooth(float initial, float rate) {
        this.value = initial;
        this.target = initial;
        this.rate = rate;
    }

    public float update(float dt) {
        value = MathUtil.approach(value, target, rate * Animations.speed(), dt);
        return value;
    }

    public float update(float target, float dt) {
        this.target = target;
        return update(dt);
    }

    public void setTarget(float t) { target = t; }

    public void set(float v) { value = v; target = v; }

    public float get() { return value; }

    public float getTarget() { return target; }
}
