package dev.wraith.animation;

/** Easing curves. All take and return 0-1 (Back and Elastic overshoot briefly). */
public enum Ease {
    LINEAR(t -> t),
    IN(t -> t * t),
    OUT(t -> 1f - (1f - t) * (1f - t)),
    IN_OUT(t -> t < 0.5f ? 2f * t * t : 1f - (float) Math.pow(-2f * t + 2f, 2) / 2f),
    IN_CUBIC(t -> t * t * t),
    OUT_CUBIC(t -> 1f - (float) Math.pow(1f - t, 3)),
    IN_OUT_CUBIC(t -> t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f),
    IN_EXPO(t -> t <= 0f ? 0f : (float) Math.pow(2, 10f * t - 10f)),
    OUT_EXPO(t -> t >= 1f ? 1f : 1f - (float) Math.pow(2, -10f * t)),
    IN_OUT_EXPO(t -> {
        if (t <= 0f || t >= 1f) return t;
        return t < 0.5f ? (float) Math.pow(2, 20f * t - 10f) / 2f : (2f - (float) Math.pow(2, -20f * t + 10f)) / 2f;
    }),
    OUT_BACK(t -> {
        float c1 = 1.40158f, c3 = c1 + 1f;
        return 1f + c3 * (float) Math.pow(t - 1f, 3) + c1 * (float) Math.pow(t - 1f, 2);
    }),
    OUT_ELASTIC(t -> {
        if (t <= 0f || t >= 1f) return t;
        double c4 = (2 * Math.PI) / 3;
        return (float) (Math.pow(2, -10 * t) * Math.sin((t * 10 - 0.75) * c4) + 1);
    });

    private final Curve curve;

    Ease(Curve curve) { this.curve = curve; }

    public float apply(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return curve.apply(t);
    }

    @FunctionalInterface
    interface Curve {
        float apply(float t);
    }
}
