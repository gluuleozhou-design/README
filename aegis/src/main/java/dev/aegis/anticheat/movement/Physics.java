package dev.aegis.anticheat.movement;

/**
 * The parts of Minecraft 1.21.4's player movement that AEGIS predicts.
 *
 * <p>Constants are the client's own, including the ones it stores as floats. Pure functions, so they can
 * be tested without a server.
 */
public final class Physics {

    /** Horizontal velocity kept per tick in air, and the factor block friction is multiplied with. */
    public static final double DRAG = 0.91F;
    public static final double VERTICAL_DRAG = 0.98F;
    public static final double DEFAULT_FRICTION = 0.6F;
    public static final double SPRINT_MULTIPLIER = 1.3F;
    public static final double AIR_ACCELERATION = 0.02F;
    public static final double SPRINT_AIR_ACCELERATION = 0.025999999F;
    public static final double SPRINT_JUMP_BOOST = 0.2;
    public static final double SLOW_FALLING_GRAVITY = 0.01;
    public static final double WATER_ACCELERATION = 0.02F;
    public static final double SPRINT_WATER_DRAG = 0.9F;
    public static final double DOLPHIN_WATER_DRAG = 0.96F;
    /** Strongest push flowing water can add in one tick. */
    public static final double WATER_CURRENT = 0.014;
    /** Fall speed of a client whose chunk has not loaded yet. */
    public static final double UNLOADED_CHUNK_FALL = -0.1 * 0.98F;

    private static final double GROUND_FACTOR = 0.21600002F;

    private Physics() {
    }

    /** Vertical velocity after a tick that moved {@code dy} under the given gravity. */
    public static double fall(double dy, double gravity) {
        return (dy - gravity) * VERTICAL_DRAG;
    }

    /** Vertical velocity after landing on slime at {@code landingVelocity}, which is negative. */
    public static double bounce(double landingVelocity, double gravity) {
        return fall(Math.max(0.0, -landingVelocity), gravity);
    }

    /** Most velocity walking input can add in one tick on a block with this friction. */
    public static double groundAcceleration(double movementSpeed, double friction) {
        return movementSpeed * (GROUND_FACTOR / (friction * friction * friction));
    }

    public static double airAcceleration(boolean sprinting) {
        return sprinting ? SPRINT_AIR_ACCELERATION : AIR_ACCELERATION;
    }

    /** Share of horizontal velocity kept after a tick. */
    public static double retention(boolean onGround, double friction) {
        return onGround ? friction * DRAG : DRAG;
    }

    public static double lerp(double t, double from, double to) {
        return from + t * (to - from);
    }

    public static double horizontal(double x, double z) {
        return Math.sqrt(x * x + z * z);
    }
}
