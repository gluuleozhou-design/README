package dev.aegis.anticheat.movement;

import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/**
 * One client tick of movement next to what vanilla physics allowed for it.
 *
 * <p>One instance per player, overwritten every tick, so checks must not keep it. Questions that need the
 * world are answered lazily and remembered, because most ticks are ordinary and never ask them.
 */
public final class MovementSample {

    /** How far below the feet a surface still counts as standing on it. */
    private static final double SUPPORT_DEPTH = 0.05;
    private static final double EPSILON = 1.0E-4;
    /** Most a single overlapping entity can push a player per tick. */
    private static final double ENTITY_PUSH = 0.05;

    private static final byte UNKNOWN = 0;
    private static final byte YES = 1;
    private static final byte NO = 2;

    private final MovementTracker tracker;
    private final Player player;

    double beforeX;
    double beforeZ;
    double fromX;
    double fromY;
    double fromZ;
    double x;
    double y;
    double z;
    double dx;
    double dy;
    double dz;
    double horizontal;
    double previousDy;

    boolean groundClaimed;
    boolean onGround;
    boolean wasOnGround;
    boolean collided;
    boolean wasCollided;
    boolean sprinting;
    boolean blockChangePending;
    boolean idle;

    double carriedSpeed;
    double carriedX;
    double carriedZ;
    boolean carryExact;
    double acceleration;
    double jumpBoost;
    double impulseSpeed;
    double maxHorizontal;

    double gravityMin;
    double gravityMax;
    double landingVelocity;
    double impulseUp;
    double jumpMin;
    double jumpMax;
    double stepHeight;
    double scale;

    byte supportFrom;
    byte supportNow;
    private byte ceiling;
    private byte wall;
    private double push;

    MovementSample(MovementTracker tracker, Player player) {
        this.tracker = tracker;
        this.player = player;
    }

    void begin() {
        beforeX = fromX;
        beforeZ = fromZ;
        supportFrom = supportNow;
        supportNow = UNKNOWN;
        ceiling = UNKNOWN;
        wall = UNKNOWN;
        push = -1.0;
    }

    void forgetSupport() {
        supportFrom = UNKNOWN;
        supportNow = UNKNOWN;
    }

    // ---- what the client did -----------------------------------------------------------------------

    public double fromX() {
        return fromX;
    }

    public double fromY() {
        return fromY;
    }

    public double fromZ() {
        return fromZ;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public double dy() {
        return dy;
    }

    /** Horizontal distance moved, in blocks. */
    public double horizontal() {
        return horizontal;
    }

    /** Whether the client says it stands on something after this tick. */
    public boolean onGround() {
        return onGround;
    }

    /** Whether any packet of this tick claimed ground, including extra ones slipped in between. */
    public boolean groundClaimed() {
        return groundClaimed;
    }

    /** Whether the client said it stood on something before this tick. */
    public boolean wasOnGround() {
        return wasOnGround;
    }

    public boolean sprinting() {
        return sprinting;
    }

    public boolean blockChangePending() {
        return blockChangePending;
    }

    /** True when the player neither moved nor could have been expected to. */
    public boolean idle() {
        return idle;
    }

    // ---- what physics allowed ----------------------------------------------------------------------

    /** Furthest the player could have moved horizontally this tick. */
    public double maxHorizontal() {
        return maxHorizontal;
    }

    /** Upper bound of the speed left over from the previous tick. */
    public double carriedSpeed() {
        return carriedSpeed;
    }

    /** Most speed the player's own input could add this tick. */
    public double acceleration() {
        return acceleration;
    }

    public double jumpBoost() {
        return jumpBoost;
    }

    public double impulseSpeed() {
        return impulseSpeed;
    }

    /** True when the carried velocity is known precisely, not just as an upper bound. */
    public boolean carryExact() {
        return carryExact;
    }

    /** How far this tick's movement strays from the carried velocity, in any direction. */
    public double deviation() {
        return Physics.horizontal(dx - carriedX, dz - carriedZ);
    }

    /** Highest vertical movement gravity permits for a player who did not start on the ground. */
    public double maxFall() {
        return Physics.fall(startedOnGround() ? 0.0 : previousDy, gravityMin);
    }

    /** Lowest vertical movement gravity permits for a player who did not start on the ground. */
    public double minFall() {
        return Physics.fall(startedOnGround() ? 0.0 : previousDy, gravityMax);
    }

    public double previousDy() {
        return previousDy;
    }

    /** Highest vertical movement from bounces and server-sent velocity, or negative infinity without any. */
    public double maxExternalUp() {
        double up = impulseUp;
        if (tracker.recently(MovementContext.BOUNCY, 2) && landingVelocity < 0.0) {
            up = Math.max(up, Physics.bounce(landingVelocity, gravityMin));
        }
        return up;
    }

    public double jumpMin() {
        return jumpMin;
    }

    public double jumpMax() {
        return jumpMax;
    }

    public double stepHeight() {
        return stepHeight;
    }

    // ---- questions about the world -----------------------------------------------------------------

    /**
     * Whether something solid is directly below the player after this tick.
     *
     * <p>The client settles its height before it moves sideways. A player who just stepped off an edge is therefore
     * still on the ground, held by what was below the spot the step began at.
     */
    public boolean supportedNow() {
        if (supportNow == UNKNOWN) {
            supportNow = supported(x, y, z) || supported(fromX, y, fromZ) ? YES : NO;
        }
        return supportNow == YES;
    }

    /** Whether the player really stood on something before this tick, not just said so. */
    public boolean startedOnGround() {
        if (!wasOnGround) {
            return false;
        }
        if (supportFrom == UNKNOWN) {
            supportFrom = supported(fromX, fromY, fromZ) || supported(beforeX, fromY, beforeZ) ? YES : NO;
        }
        return supportFrom == YES;
    }

    private boolean supported(double px, double py, double pz) {
        double half = halfWidth();
        return solid(px - half, py - SUPPORT_DEPTH, pz - half, px + half, py - EPSILON, pz + half);
    }

    /** Whether something above the head could have cut a jump short. */
    public boolean ceilingAbove() {
        if (ceiling == UNKNOWN) {
            double half = halfWidth();
            // From the lowest possible head height (crawling is 0.6 tall) to the top of a full jump.
            double bottom = fromY + Math.min(player.getHeight(), 1.5 * scale) - 0.01;
            double top = fromY + 1.8 * scale + jumpMax + 0.05;
            ceiling = solid(fromX - half, bottom, fromZ - half, fromX + half, top, fromZ + half)
                || solid(x - half, bottom, z - half, x + half, top, z + half) ? YES : NO;
        }
        return ceiling == YES;
    }

    /** Whether a wall was close enough on either end of this tick to have changed the player's direction. */
    public boolean wallContact() {
        if (wall == UNKNOWN) {
            double half = halfWidth() + 0.1;
            double height = 1.8 * scale;
            wall = solid(fromX - half, fromY + EPSILON, fromZ - half, fromX + half, fromY + height, fromZ + half)
                || solid(x - half, y + EPSILON, z - half, x + half, y + height, z + half) ? YES : NO;
        }
        return wall == YES;
    }

    /** Speed that entities overlapping the player could have added this tick. */
    public double entityPush() {
        if (push < 0.0) {
            push = 0.0;
            for (Entity entity : player.getNearbyEntities(1.5, 1.0, 1.5)) {
                if (entity instanceof LivingEntity || entity instanceof org.bukkit.entity.Vehicle) {
                    push += ENTITY_PUSH;
                }
            }
        }
        return push;
    }

    /** Whether a solid entity such as a boat or shulker is close enough to stand on. */
    public boolean nearSolidEntity() {
        for (Entity entity : player.getNearbyEntities(1.5, 2.0, 1.5)) {
            if (entity instanceof org.bukkit.entity.Boat || entity instanceof org.bukkit.entity.Shulker
                || entity instanceof org.bukkit.entity.Minecart) {
                return true;
            }
        }
        return false;
    }

    private double halfWidth() {
        return 0.3 * scale;
    }

    private boolean solid(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        World world = player.getWorld();
        return world.hasCollisionsIn(new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ));
    }
}
