package dev.aegis.anticheat.data;

/**
 * A server-side value the client learns about late, such as an attribute or potion level.
 *
 * <p>After a change both the old and new value are possible until the client has acknowledged a server tick
 * past the change. Checks read {@link #max()} or {@link #min()}, whichever favours the player.
 */
public final class LaggedValue {

    /** Attribute and effect packets can leave one tick after the change, plus one tick to be certain. */
    private static final int SETTLE_TICKS = 2;

    private double current;
    private double max;
    private double min;
    private int settledAt;
    private boolean initialised;

    public void sample(double value, int serverTick, int ackedServerTick) {
        if (!initialised) {
            initialised = true;
            current = max = min = value;
            return;
        }
        if (value != current) {
            current = value;
            max = Math.max(max, value);
            min = Math.min(min, value);
            settledAt = serverTick + SETTLE_TICKS;
        } else if (max != min && ackedServerTick >= settledAt) {
            max = min = current;
        }
    }

    public double max() {
        return max;
    }

    public double min() {
        return min;
    }

    /** True when the value is, or may still be, in effect for the client. */
    public boolean possible() {
        return max > 0.0;
    }
}
