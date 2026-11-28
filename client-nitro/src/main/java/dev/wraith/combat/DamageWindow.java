package dev.wraith.combat;

import java.util.function.DoubleSupplier;

/**
 * One player's damage immunity as seen from your side.
 * <p>
 * Vanilla: a hit that starts a window sets it for 10 server ticks; inside it a weaker hit does
 * nothing and a stronger one only its excess over the last (compared before armour), without
 * restarting it. Only a window start shows on other screens (the hurt flash).
 * <p>
 * Everything here is counted in your own ticks, as the tick an action of yours is <i>sent</i>:
 * every action lands the same delay later, so a window your hit started at tick T ends for your
 * actions at T + 10 whatever the ping. Windows other people start are seen as a flash one
 * half-trip after they began, and your actions take another half-trip to land, so they end
 * {@code 10 - latency} of your ticks after the flash.
 * <p>
 * Your own hit opens a window straight away (counted from when it was sent) and keeps the old
 * state to fall back on: if its flash never shows up within a round trip, it didn't start one
 * (it landed inside immunity, or missed) and the old state comes back.
 */
public final class DamageWindow {
    private static final int NONE = Integer.MIN_VALUE / 4;

    private int until = NONE;
    private float raw;
    private int pendingAt = NONE, prevUntil = NONE;
    private float prevRaw;
    private int lastHurt, lastFlash = NONE;
    private final int[] delays = new int[6];
    private int delayCount;

    /** An action sent at {@code tick} lands inside the window. */
    public boolean immuneAt(int tick) { return tick < until; }

    /** Ticks from {@code tick} until actions land outside it (0 if they already do). */
    public int left(int tick) { return Math.max(0, until - tick); }

    /** First tick whose actions land outside the window. */
    public int until() { return until; }

    /** The hit to beat (vanilla's lastDamageTaken), before armour. */
    public float raw() { return raw; }

    /** The part of a hit of {@code hitRaw} (before armour) that counts when sent at {@code tick}. */
    public float applied(float hitRaw, int tick) { return tick < until ? BlastMath.excess(hitRaw, raw) : hitRaw; }

    /** A hit of yours is on its way and its flash hasn't shown yet. */
    public boolean pending() { return pendingAt != NONE; }

    /** When the last window start showed up (your ticks), or a very old tick. */
    public int lastFlash() { return lastFlash; }

    /** Spread of the measured delays between your hits and their flash: how much the timing wobbles. */
    public int jitter() {
        if (delayCount < 2) return 0;
        int n = Math.min(delayCount, delays.length), lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            lo = Math.min(lo, delays[i]);
            hi = Math.max(hi, delays[i]);
        }
        return hi - lo;
    }

    /** Your own hit or blast of {@code r} (before armour), sent at {@code tick}. */
    public void own(int tick, float r, int length) {
        if (r <= 0f) return;
        if (tick < until) {
            raw = Math.max(raw, r); // inside: the bar rises to the bigger hit, the window carries on
            return;
        }
        if (pendingAt == NONE) {
            prevUntil = until;
            prevRaw = raw;
        }
        until = tick + length;
        raw = r;
        pendingAt = tick;
    }

    /**
     * Once a tick, with their {@code hurtTime} (10 the moment a window start shows on your screen,
     * then counting down). {@code othersRaw} estimates the hit when someone else started it.
     * @return true when a window someone else started was just seen
     */
    public boolean observe(int tick, int hurtTime, int latency, int length, DoubleSupplier othersRaw) {
        boolean fresh = hurtTime > lastHurt && hurtTime >= 8;
        lastHurt = hurtTime;
        if (fresh) {
            int seen = tick - Math.max(0, 10 - hurtTime);
            lastFlash = seen;
            if (pendingAt != NONE && seen - pendingAt >= 0 && seen - pendingAt <= latency + 4) {
                note(seen - pendingAt);
                pendingAt = NONE; // yours arrived: the window you counted is real
                return false;
            }
            until = seen + length - latency;
            raw = (float) othersRaw.getAsDouble();
            pendingAt = NONE;
            return true;
        }
        if (pendingAt != NONE && tick - pendingAt > latency + 4) {
            until = prevUntil; // no flash: that hit didn't start a window
            raw = prevRaw;
            pendingAt = NONE;
        }
        return false;
    }

    private void note(int delay) {
        delays[delayCount % delays.length] = delay;
        delayCount++;
    }

    public void reset() {
        until = NONE;
        raw = 0f;
        pendingAt = NONE;
        prevUntil = NONE;
        prevRaw = 0f;
        lastHurt = 0;
        lastFlash = NONE;
        delayCount = 0;
    }
}
