package dev.aegis.anticheat.movement;

import dev.aegis.anticheat.data.LaggedValue;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientTick;
import dev.aegis.anticheat.packet.Impulse;
import java.util.Arrays;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Follows one player's movement tick by tick and works out what vanilla physics allowed.
 *
 * <p>Positions come only from the client's packets, never from the server's copy of the player, so each tick
 * is judged against the client's own previous tick. Whatever the server changes from its side (velocity,
 * attributes, effects, flight) counts from the moment it could have reached the client until the client has
 * acknowledged that it is gone.
 */
public final class MovementTracker {

    private static final MovementContext[] CONTEXTS = MovementContext.values();
    private static final int NEVER = Integer.MIN_VALUE / 2;

    private final Player player;
    private final MovementSample sample;
    private final int[] lastActive = new int[CONTEXTS.length];
    private final int[] heldUntil = new int[CONTEXTS.length];

    private Surroundings here = new Surroundings();
    private Surroundings spare = new Surroundings();
    /** The blocks around where the current tick started. */
    private Surroundings start = here;
    private int tick;
    private boolean initialised;
    private boolean momentumKnown;

    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;
    private float previousYaw;
    private float previousPitch;
    private boolean onGround;
    private boolean collided;
    private boolean sprinting;
    private boolean sneaking;

    private double carriedSpeed;
    private double carriedX;
    private double carriedZ;
    private boolean carryExact;
    private double sneakVelocity;
    private double lastDy;
    private double minFriction = Physics.DEFAULT_FRICTION;
    private double maxFriction = Physics.DEFAULT_FRICTION;
    private double startMinFriction = Physics.DEFAULT_FRICTION;
    private double startMaxFriction = Physics.DEFAULT_FRICTION;
    private double landingVelocity;

    private final LaggedValue walkSpeed = new LaggedValue();
    private final LaggedValue gravity = new LaggedValue();
    private final LaggedValue jumpStrength = new LaggedValue();
    private final LaggedValue stepHeight = new LaggedValue();
    private final LaggedValue scale = new LaggedValue();
    private final LaggedValue efficiency = new LaggedValue();
    private final LaggedValue sneakSpeed = new LaggedValue();
    private final LaggedValue waterEfficiency = new LaggedValue();
    private final LaggedValue jumpBoost = new LaggedValue();
    private final LaggedValue levitation = new LaggedValue();
    private final LaggedValue slowFalling = new LaggedValue();
    private final LaggedValue dolphinsGrace = new LaggedValue();
    private final LaggedValue flight = new LaggedValue();
    private final LaggedValue gliding = new LaggedValue();
    private final LaggedValue riptide = new LaggedValue();
    private final LaggedValue vehicle = new LaggedValue();

    public MovementTracker(Player player) {
        this.player = player;
        this.sample = new MovementSample(this, player);
        Arrays.fill(lastActive, NEVER);
        Arrays.fill(heldUntil, NEVER);
    }

    // ---- state other systems use -------------------------------------------------------------------

    /** Client ticks processed so far. The clock for everything measured in client ticks. */
    public int tick() {
        return tick;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public float previousYaw() {
        return previousYaw;
    }

    public float previousPitch() {
        return previousPitch;
    }

    public boolean clientSprinting() {
        return sprinting;
    }

    public double scale() {
        return scale.max();
    }

    /** The blocks around the player's current position. */
    public Surroundings surroundings() {
        return here;
    }

    public int since(MovementContext context) {
        return tick - lastActive[context.ordinal()];
    }

    /** True when the context applied within the last {@code ticks} client ticks, this one included. */
    public boolean recently(MovementContext context, int ticks) {
        return since(context) < ticks;
    }

    public boolean recentlyAny(int ticks, MovementContext... contexts) {
        for (MovementContext context : contexts) {
            if (since(context) < ticks) {
                return true;
            }
        }
        return false;
    }

    /** Keeps a context active until the client has processed the given server tick. */
    public void hold(MovementContext context, int untilServerTick) {
        heldUntil[context.ordinal()] = Math.max(heldUntil[context.ordinal()], untilServerTick);
    }

    /** Names what recently influenced this player, for the diagnostics in an alert. */
    public String describeContext() {
        StringBuilder text = new StringBuilder(48);
        text.append("on ").append(here.ground().getKey().getKey());
        for (MovementContext context : CONTEXTS) {
            int age = since(context);
            if (age < 40) {
                text.append(", ").append(context.label());
                if (age > 0) {
                    text.append(' ').append(age).append("t ago");
                }
            }
        }
        return text.toString();
    }

    private void mark(MovementContext context) {
        lastActive[context.ordinal()] = tick;
    }

    // ---- per tick ----------------------------------------------------------------------------------

    /** Forgets everything about previous movement, as the client does when it respawns. */
    private void reset() {
        initialised = false;
        momentumKnown = false;
        sprinting = false;
        sneaking = false;
        onGround = false;
        clearCarry();
        sample.forgetSupport();
    }

    private void clearCarry() {
        carriedSpeed = 0.0;
        carriedX = 0.0;
        carriedZ = 0.0;
        carryExact = false;
        sneakVelocity = 0.0;
        lastDy = 0.0;
        landingVelocity = 0.0;
    }

    /**
     * Advances by one client tick.
     *
     * @return the tick's movement, or null when it cannot be judged (joining, changing worlds, unloaded chunks)
     */
    public MovementSample update(ClientTick input, int serverTick) {
        tick++;
        if (input.worldChangePending() || player.isDead()) {
            reset();
            mark(MovementContext.RESPAWN);
            return null;
        }
        if (input.respawned()) {
            reset();
            mark(MovementContext.RESPAWN);
        }
        int acked = input.ackedServerTick() >= 0 ? input.ackedServerTick() : estimateAck(serverTick);
        boolean wasSprinting = sprinting;
        boolean wasSneaking = sneaking;
        readCommands(input);

        double fromX = x;
        double fromY = y;
        double fromZ = z;
        previousYaw = yaw;
        previousPitch = pitch;
        if (input.teleported()) {
            fromX = input.teleportX();
            fromY = input.teleportY();
            fromZ = input.teleportZ();
            previousYaw = input.teleportYaw();
            previousPitch = input.teleportPitch();
            mark(MovementContext.TELEPORT);
            carriedSpeed = Math.max(carriedSpeed, input.teleportSpeed());
            carryExact = false;
            sample.forgetSupport();
        }
        yaw = input.hasRotation() ? input.yaw() : previousYaw;
        pitch = input.hasRotation() ? input.pitch() : previousPitch;
        x = input.hasPosition() ? input.x() : fromX;
        y = input.hasPosition() ? input.y() : fromY;
        z = input.hasPosition() ? input.z() : fromZ;

        sampleServerState(serverTick, acked);
        if (!initialised) {
            if (input.hasPosition() || input.teleported()) {
                initialised = true;
                here.scan(player.getWorld(), x, y, z, 0.6 * scale.max(), 1.8 * scale.max());
            }
            mark(MovementContext.RESPAWN);
            // Both are only reported when they change, which may have been before monitoring started.
            sprinting = player.isSprinting();
            sneaking = player.isSneaking();
            onGround = input.onGround();
            collided = input.horizontalCollision();
            return null;
        }

        if (input.hasPosition() || input.teleported() || input.blockChangePending()) {
            start = here;
            here = spare;
            spare = start;
            here.scan(player.getWorld(), x, y, z, 0.6 * scale.max(), 1.8 * scale.max());
            if (input.teleported()) {
                start.scan(player.getWorld(), fromX, fromY, fromZ, 0.6 * scale.max(), 1.8 * scale.max());
            }
        } else {
            start = here;
        }
        boolean nowOnGround = input.movePackets() > 0 ? input.onGround() : onGround;
        boolean nowCollided = input.movePackets() > 0 ? input.horizontalCollision() : collided;
        markContexts(input, sneaking || wasSneaking, nowCollided || collided);

        MovementSample s = sample;
        s.begin();
        if (input.teleported()) {
            s.beforeX = fromX;
            s.beforeZ = fromZ;
        }
        s.fromX = fromX;
        s.fromY = fromY;
        s.fromZ = fromZ;
        s.x = x;
        s.y = y;
        s.z = z;
        s.dx = x - fromX;
        s.dy = y - fromY;
        s.dz = z - fromZ;
        s.horizontal = Physics.horizontal(s.dx, s.dz);
        s.previousDy = lastDy;
        s.groundClaimed = input.groundClaimed() || nowOnGround;
        s.onGround = nowOnGround;
        s.wasOnGround = onGround;
        s.collided = nowCollided;
        s.wasCollided = collided;
        s.sprinting = sprinting || wasSprinting;
        s.blockChangePending = input.blockChangePending();
        s.scale = scale.max();
        s.idle = s.horizontal == 0.0 && s.dy == 0.0 && nowOnGround && onGround && !input.teleported();
        // A player who stepped off an edge is still slowed by the block that was left, for one more tick.
        minFriction = Math.min(start.minFriction(), startMinFriction);
        maxFriction = Math.max(start.maxFriction(), startMaxFriction);
        startMinFriction = start.minFriction();
        startMaxFriction = start.maxFriction();
        predictHorizontal(s, input);
        predictVertical(s, input);

        boolean loaded = here.loaded() && start.loaded();
        carryOver(s);
        onGround = nowOnGround;
        collided = nowCollided;
        boolean judgeable = loaded && momentumKnown;
        momentumKnown = true; // a player may already be moving when monitoring starts
        return judgeable ? s : null;
    }

    private int estimateAck(int serverTick) {
        return serverTick - player.getPing() / 50 - 3;
    }

    private void readCommands(ClientTick input) {
        for (ClientAction action : input.actions()) {
            if (action instanceof ClientAction.Command command) {
                switch (command.type()) {
                    case START_SPRINTING -> sprinting = true;
                    case STOP_SPRINTING -> sprinting = false;
                    case PRESS_SHIFT_KEY -> sneaking = true;
                    case RELEASE_SHIFT_KEY -> sneaking = false;
                    default -> {
                        // does not affect movement
                    }
                }
            }
        }
    }

    private void sampleServerState(int serverTick, int acked) {
        double speed = attribute(Attribute.MOVEMENT_SPEED, 0.1);
        // Compare without the sprint modifier; the client's own sprint state is applied instead.
        walkSpeed.sample(player.isSprinting() ? speed / Physics.SPRINT_MULTIPLIER : speed, serverTick, acked);
        gravity.sample(attribute(Attribute.GRAVITY, 0.08), serverTick, acked);
        jumpStrength.sample(attribute(Attribute.JUMP_STRENGTH, 0.42F), serverTick, acked);
        stepHeight.sample(attribute(Attribute.STEP_HEIGHT, 0.6), serverTick, acked);
        scale.sample(attribute(Attribute.SCALE, 1.0), serverTick, acked);
        efficiency.sample(attribute(Attribute.MOVEMENT_EFFICIENCY, 0.0), serverTick, acked);
        sneakSpeed.sample(attribute(Attribute.SNEAKING_SPEED, 0.3), serverTick, acked);
        waterEfficiency.sample(attribute(Attribute.WATER_MOVEMENT_EFFICIENCY, 0.0), serverTick, acked);
        jumpBoost.sample(level(PotionEffectType.JUMP_BOOST), serverTick, acked);
        levitation.sample(level(PotionEffectType.LEVITATION), serverTick, acked);
        slowFalling.sample(level(PotionEffectType.SLOW_FALLING), serverTick, acked);
        dolphinsGrace.sample(level(PotionEffectType.DOLPHINS_GRACE), serverTick, acked);
        flight.sample(player.getAllowFlight() || player.isFlying() ? 1.0 : 0.0, serverTick, acked);
        gliding.sample(player.isGliding() ? 1.0 : 0.0, serverTick, acked);
        riptide.sample(player.isRiptiding() ? 1.0 : 0.0, serverTick, acked);
        vehicle.sample(player.isInsideVehicle() || player.isSleeping() ? 1.0 : 0.0, serverTick, acked);
        for (int i = 0; i < heldUntil.length; i++) {
            if (heldUntil[i] > acked) {
                lastActive[i] = tick;
            }
        }
    }

    private double attribute(Attribute attribute, double fallback) {
        AttributeInstance instance = player.getAttribute(attribute);
        return instance == null ? fallback : instance.getValue();
    }

    private int level(PotionEffectType type) {
        PotionEffect effect = player.getPotionEffect(type);
        return effect == null ? 0 : effect.getAmplifier() + 1;
    }

    private void markContexts(ClientTick input, boolean sneakingNow, boolean wallNow) {
        markIf(flight.possible(), MovementContext.FLIGHT);
        markIf(gliding.possible(), MovementContext.GLIDING);
        markIf(riptide.possible(), MovementContext.RIPTIDE);
        markIf(vehicle.possible(), MovementContext.VEHICLE);
        markIf(levitation.possible(), MovementContext.LEVITATION);
        markIf(here.fluid() || start.fluid(), MovementContext.FLUID);
        markIf(here.climbable() || start.climbable(), MovementContext.CLIMBING);
        markIf(here.sticky() || start.sticky(), MovementContext.STICKY);
        markIf(here.honey() || start.honey(), MovementContext.HONEY);
        markIf(here.bouncy() || start.bouncy(), MovementContext.BOUNCY);
        markIf(here.piston() || start.piston(), MovementContext.PISTON);
        markIf(here.shulkerBox() || start.shulkerBox(), MovementContext.SHULKER_BOX);
        markIf(sneakingNow, MovementContext.SNEAKING);
        markIf(wallNow, MovementContext.COLLISION);
        markIf(input.attacks() > 0, MovementContext.ATTACK);
        markIf(input.blockChangePending(), MovementContext.BLOCK_CHANGE);
        for (Impulse impulse : input.impulses()) {
            mark(impulse.additive() ? MovementContext.EXPLOSION : MovementContext.KNOCKBACK);
        }
        for (ClientAction action : input.actions()) {
            if (action instanceof ClientAction.UseOnBlock || action instanceof ClientAction.Dig) {
                mark(MovementContext.PLACE);
            }
        }
    }

    private void markIf(boolean active, MovementContext context) {
        if (active) {
            lastActive[context.ordinal()] = tick;
        }
    }

    private void predictHorizontal(MovementSample s, ClientTick input) {
        double speed = walkSpeed.max() * (s.sprinting ? Physics.SPRINT_MULTIPLIER : 1.0);
        double acceleration = Physics.airAcceleration(s.sprinting);
        if (s.wasOnGround) {
            acceleration = Math.max(acceleration, Physics.groundAcceleration(speed, minFriction));
        }
        if (recently(MovementContext.FLUID, 2)) {
            acceleration = Math.max(acceleration, Physics.lerp(Math.min(1.0, waterEfficiency.max()),
                Physics.WATER_ACCELERATION, speed)) + Physics.WATER_CURRENT;
        }
        double base = carriedSpeed;
        double pushes = 0.0;
        for (Impulse impulse : input.impulses()) {
            if (impulse.additive()) {
                pushes += impulse.horizontal();
            } else {
                base = Math.max(base, impulse.horizontal());
            }
        }
        s.carriedSpeed = carriedSpeed;
        s.carriedX = carriedX;
        s.carriedZ = carriedZ;
        s.carryExact = carryExact && input.impulses().isEmpty();
        s.acceleration = acceleration;
        s.impulseSpeed = Math.max(0.0, base - carriedSpeed) + pushes;
        // Jumping against an edge at head height is resolved like a step of height zero, which leaves only the boost.
        boolean jumped = s.dy > 0.0 || s.dy == 0.0 && !s.onGround;
        s.jumpBoost = s.wasOnGround && s.sprinting && jumped ? Physics.SPRINT_JUMP_BOOST : 0.0;
        s.maxHorizontal = base + pushes + acceleration + s.jumpBoost;
    }

    private void predictVertical(MovementSample s, ClientTick input) {
        s.gravityMax = gravity.max();
        s.gravityMin = slowFalling.possible() ? Math.min(gravity.min(), Physics.SLOW_FALLING_GRAVITY) : gravity.min();
        s.landingVelocity = landingVelocity;
        s.stepHeight = stepHeight.max();
        s.jumpMax = jumpStrength.max() + 0.1 * jumpBoost.max();
        s.jumpMin = jumpStrength.min() * (recently(MovementContext.HONEY, 1) ? 0.5 : 1.0) + 0.1 * jumpBoost.min();
        s.impulseUp = Double.NEGATIVE_INFINITY;
        double pushUp = 0.0;
        for (Impulse impulse : input.impulses()) {
            if (impulse.additive()) {
                pushUp += Math.max(0.0, impulse.y());
                s.impulseUp = Math.max(s.impulseUp, 0.0);
            } else {
                s.impulseUp = Math.max(s.impulseUp, impulse.y());
            }
        }
        if (pushUp > 0.0) {
            s.impulseUp = Math.max(Math.max(s.impulseUp, 0.0), Math.max(lastDy, s.wasOnGround ? s.jumpMax : 0.0)) + pushUp;
        }
    }

    /** Works out the velocity the client keeps for its next tick. */
    private void carryOver(MovementSample s) {
        double retention = Physics.retention(s.wasOnGround, maxFriction);
        boolean fluid = recently(MovementContext.FLUID, 2);
        if (fluid) {
            retention = Math.max(retention,
                dolphinsGrace.possible() ? Physics.DOLPHIN_WATER_DRAG : Physics.SPRINT_WATER_DRAG);
        }
        double factor = Physics.lerp(Math.min(1.0, efficiency.max()), here.maxSpeedFactor(), 1.0);
        carriedSpeed = s.horizontal * retention * factor;
        if (recently(MovementContext.SNEAKING, 2) && s.wasOnGround) {
            // Backing off from an edge stops the movement but not the velocity behind it.
            sneakVelocity = sneakVelocity * retention + s.acceleration * Math.min(1.0, sneakSpeed.max());
            carriedSpeed = Math.max(carriedSpeed, sneakVelocity * retention * factor);
        } else {
            sneakVelocity = 0.0;
        }
        carriedX = s.dx * retention * factor;
        carriedZ = s.dz * retention * factor;
        carryExact = !fluid && minFriction == maxFriction && start.uniform() && here.uniform();
        landingVelocity = s.onGround && !s.wasOnGround ? Math.min(s.dy, Physics.fall(lastDy, gravity.max())) : 0.0;
        lastDy = s.dy;
    }
}
