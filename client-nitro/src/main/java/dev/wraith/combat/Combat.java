package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.Optional;

/** Attack helpers shared by the sword modules. */
public final class Combat {
    private Combat() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    public static boolean isWeapon(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        if (s.getItem() instanceof SwordItem || s.getItem() instanceof AxeItem) return true;
        if (s.getItem() instanceof net.minecraft.item.MaceItem || s.getItem() instanceof net.minecraft.item.TridentItem) return false;
        // a server's own weapon (custom items are often paper or sticks with attack damage added);
        // tools (pickaxes, shovels, hoes, shears) are never weapons
        if (s.contains(net.minecraft.component.DataComponentTypes.TOOL)) return false;
        return customAttackDamage(s) >= 3.0;
    }

    /** Attack damage an item adds in the main hand (its attribute modifiers). */
    private static double customAttackDamage(ItemStack s) {
        double[] sum = {0};
        s.applyAttributeModifiers(net.minecraft.entity.EquipmentSlot.MAINHAND, (attr, mod) -> {
            if (attr.equals(net.minecraft.entity.attribute.EntityAttributes.ATTACK_DAMAGE)
                    && mod instanceof net.minecraft.entity.attribute.EntityAttributeModifier m) sum[0] += m.value();
        });
        return sum[0];
    }

    public static boolean isAxe(ItemStack s) { return s != null && s.getItem() instanceof AxeItem; }

    /** Hotbar slot of a sword (the knockback weapon), falling back to an axe, or -1. */
    public static int findSword() {
        ClientPlayerEntity p = mc().player;
        if (p == null) return -1;
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).getItem() instanceof SwordItem) return i;
        for (int i = 0; i < 9; i++) if (isAxe(p.getInventory().getStack(i))) return i;
        return -1;
    }

    /** Crosshair on the target's drawn hitbox or on where the server has them (they differ at speed). */
    public static boolean onCrosshair(Entity t, double range) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return false;
        return rayHitsBox(serverBox(t), p.getRotationVector(), range, false) || rayHits(t, p.getRotationVector(), range, false);
    }

    /** True while Auto Retreat is pulling you out: fighting modules hold off. */
    public static boolean retreating() {
        dev.wraith.WraithClient w = dev.wraith.WraithClient.get();
        return w != null && w.modules() != null && w.modules().get(dev.wraith.module.impl.combat.AutoRetreat.class).isRetreating();
    }

    /** Attack cooldown, 0-1. */
    public static float cooldown() {
        ClientPlayerEntity p = mc().player;
        if (p == null) return 0f;
        if (Rules.legacy()) return 1f; // 1.8 combat: no attack cooldown, every hit is a full hit
        return p.getAttackCooldownProgress(0.5f);
    }

    /** Whether a hit right now would be a critical (vanilla's own conditions, minus cooldown). */
    public static boolean canCrit() {
        ClientPlayerEntity p = mc().player;
        return p != null && p.fallDistance > 0f && !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater()
                && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.hasVehicle() && !p.isSprinting();
    }

    /** In the air in a way that will reach a crit window (jumping or falling). */
    public static boolean airborne() {
        ClientPlayerEntity p = mc().player;
        return p != null && !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater() && !p.hasVehicle();
    }

    private static int sprintReset;

    /** Last time one of your hits went into a raised shield with an axe (it's down for 5 seconds). */
    public static long lastShieldBreak;
    /** Your last attack (any: yours or a module's) and when vanilla sent it. */
    public static net.minecraft.entity.Entity lastAttacked;
    public static long lastAttackAt;
    private static int attacksThisTick;

    /** Set by a mixin at the start of every attack of yours: sprinting (on your side), and the charge going in. */
    public static boolean sprintingIntoHit;
    public static float chargeIntoHit = 1f;
    /** Whether the last movement packet told the server you were sprinting. */
    public static boolean sentSprinting;
    // what the server believes about your sprint: the client only tells it when its own flag
    // changes, and a knockback hit turns it off on the server without the client knowing
    private static boolean sprintToldServer, serverSprint;

    /**
     * Whether the server thinks you're sprinting right now (what decides sprint knockback and
     * crits). After a knockback hit it's off until your sprint goes off and on again on your side
     * (a W-tap): hold sprint through a combo and you stay fast while every hit after the first is a
     * non-sprint hit that can crit.
     */
    public static boolean serverSprinting() { return serverSprint; }

    public static void onAttacked(net.minecraft.entity.Entity target) {
        // the server turns your sprint off after a hit that knocks back (sprinting, over 90% charge,
        // or any sprint hit on 1.8 rules) and actually lands (not into their damage immunity)
        boolean landed = !(target instanceof net.minecraft.entity.LivingEntity l && l.hurtTime > 1);
        if (serverSprint && landed && (Rules.legacy() || chargeIntoHit > 0.9f)) serverSprint = false;
        if (target instanceof net.minecraft.entity.LivingEntity le0) Duel.ownHit(le0);
        lastAttacked = target;
        lastAttackAt = System.currentTimeMillis();
        ClientPlayerEntity p = mc().player;
        if (p != null && target instanceof net.minecraft.entity.LivingEntity le && le.isBlocking() && isAxe(p.getMainHandStack())) {
            lastShieldBreak = lastAttackAt;
        }
        var w = dev.wraith.WraithClient.get();
        if (w != null && w.modules() != null) w.modules().get(dev.wraith.module.impl.combat.ComboTap.class).onHit(target, sprintingIntoHit);
    }

    /**
     * Tracking speed that catches up when the target is far off the crosshair (fast dives,
     * someone shooting past you) and stays calm once you're on them.
     */
    public static float catchUpSpeed(float base, Vec3d point) {
        float off = (float) Rotator.angleTo(point);
        return base * (1f + Math.min(1.4f, off / 10f));
    }

    /** A mace module is about to smash {@code t}: sword hits wait so the smash gets the tick. */
    public static boolean maceClaims(Entity t) {
        var w = dev.wraith.WraithClient.get();
        if (w == null || w.modules() == null) return false;
        return w.modules().get(dev.wraith.module.impl.mace.AutoMace.class).claims(t)
                || w.modules().get(dev.wraith.module.impl.mace.StunSlam.class).claims(t);
    }

    /** Your ping in ticks (one tick = 50 ms), 0-3. */
    public static int pingTicks() {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.getNetworkHandler() == null) return 1;
        var e = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
        return e == null ? 1 : MathHelper.clamp(e.getLatency() / 50, 0, 3);
    }

    /** No other module has swung this tick. */
    public static boolean canAttackNow() { return attacksThisTick == 0; }

    /** A new click window (after each movement packet). */
    public static void newWindow() { attacksThisTick = 0; }

    /** An attack click that will land on someone this tick went out some other way (Auto Clicker's finger). */
    public static void noteAttack() { attacksThisTick++; }

    /**
     * Inner aim point on {@code e}'s current hitbox: the box vanilla's click is checked against
     * on the next tick. Centre horizontally, at your eye height clamped inside the body, so the
     * crosshair sits well inside the box instead of on an edge.
     */
    public static Vec3d innerPoint(Entity e) {
        ClientPlayerEntity p = mc().player;
        Box b = e.getBoundingBox();
        double y = MathHelper.clamp(p.getEyeY(), b.minY + 0.35, b.maxY - 0.35);
        return new Vec3d((b.minX + b.maxX) / 2, y, (b.minZ + b.maxZ) / 2);
    }

    /** Everything a crit needs except "not sprinting". */
    private static boolean critExceptSprint() {
        ClientPlayerEntity p = mc().player;
        return p != null && p.fallDistance > 0f && !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater()
                && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.hasVehicle();
    }

    /**
     * A W-tap: lets go of your forward and sprint keys for a couple of ticks (real key-up events),
     * which is how vanilla stops sprinting, so the server sees you not sprinting before the hit;
     * sprinting hits can never crit.
     */
    public static void sprintReset(int ticks) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return;
        sprintReset = Math.max(sprintReset, ticks);
        Move.tap(false, ticks);
        Input.hold(mc().options.sprintKey, false);
    }

    public static boolean sprintResetActive() { return sprintReset > 0; }

    /** Called right before the movement packet: remember what it tells the server about sprinting. */
    public static void beforeMovementPacket(ClientPlayerEntity p) {
        sentSprinting = p.isSprinting();
        // vanilla sends start/stop sprinting only when its flag differs from what it last sent
        if (sentSprinting != sprintToldServer) {
            sprintToldServer = sentSprinting;
            serverSprint = sentSprinting;
        }
    }

    /** New world or respawn: the server starts you not sprinting. */
    public static void resetSprintState() {
        sprintToldServer = false;
        serverSprint = false;
    }

    /** Called at the start of every tick. */
    public static void tickSprintReset() {
        ClientPlayerEntity p = mc().player;
        if (sprintReset <= 0 || p == null) return;
        sprintReset--;
        if (sprintReset > 0) {
            Input.hold(mc().options.sprintKey, false);
        } else {
            // the reset is over: give the sprint key back as it really is (still held = sprinting again)
            var w = dev.wraith.WraithClient.get();
            boolean module = w != null && w.modules().get(dev.wraith.module.impl.movement.Sprint.class).isEnabled();
            if (module) Input.hold(mc().options.sprintKey, true);
            else Input.restore(mc().options.sprintKey);
        }
    }

    /**
     * Crit timing rule, checked when everything else says "swing now".
     * <ul>
     *   <li>Off: always.</li>
     *   <li>Smart: on the ground swing now. In the air, wait for the falling crit window; if
     *   sprinting is all that blocks the crit, drop sprint first (one tick) so the hit crits. If the
     *   crit can't come (e.g. knocked upwards for a while), swing anyway after a short wait.</li>
     *   <li>Strict: crits only (drops sprint the same way).</li>
     * </ul>
     */
    private static int riseWait, fallWait;

    /**
     * Whether to swing now for a crit. Rising and falling are timed separately: a normal jump
     * spends ~7 ticks going up, and the crit window only opens on the way down, so the "don't
     * wait forever" limits must not carry over from one phase to the other (they used to, which
     * is why a manual jump never crit: the swing went out the first falling tick, still sprinting).
     */
    public static boolean critReady(String mode) {
        if (mode.equals("Off")) return true;
        ClientPlayerEntity p = mc().player;
        if (p == null) return false;
        if (critExceptSprint()) {
            // Falling. The server decides the crit from what it believes about your sprint; if
            // that's "not sprinting" (a knockback hit already turned it off), this hit crits.
            riseWait = 0;
            if (!serverSprint) {
                fallWait = 0;
                return true;
            }
            sprintReset(2); // the next movement packet says "not sprinting": swing on the tick after
            return ++fallWait > 4;
        }
        fallWait = 0;
        if (mode.equals("Strict")) return false;
        if (!airborne()) {
            // On the ground holding jump: the crit jump is about to start, keep the hit for it.
            if (mc().options.jumpKey.isPressed() && !p.isTouchingWater() && !p.isClimbing()) return ++riseWait > 12;
            riseWait = 0;
            return true;
        }
        // Rising: the crit window opens on the way down (~7 ticks for a jump). Don't wait forever
        // if you were knocked high.
        return ++riseWait > 16;
    }

    /** Attacks, routed through Breach Swap when it's enabled and applies. */
    public static boolean attack(Entity target) {
        dev.wraith.WraithClient w = dev.wraith.WraithClient.get();
        if (w != null && w.modules().get(dev.wraith.module.impl.mace.AttributeSwap.class).swapAttack(target)) return true;
        return attackRaw(target);
    }

    /**
     * Left click on {@code target} with whatever is in hand: a real attack-key press, so vanilla
     * attacks whatever its own crosshair is on. Only pressed when that is {@code target}.
     */
    public static boolean attackRaw(Entity target) {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.interactionManager == null) return false;
        if (attacksThisTick > 0) return false; // one module's hit per tick: never two modules swinging together
        if (InvUtil.handsBusy() || mc.player.isUsingItem()) return false; // eating/drinking: never interrupt it
        if (!Input.attack(target)) return false;
        attacksThisTick++;
        return true;
    }

    public static Vec3d closestPoint(Box b, Vec3d p) {
        return new Vec3d(MathHelper.clamp(p.x, b.minX, b.maxX), MathHelper.clamp(p.y, b.minY, b.maxY), MathHelper.clamp(p.z, b.minZ, b.maxZ));
    }

    /**
     * Where the server last said {@code e} is. Other players are drawn sliding towards their
     * server position over a few ticks, so at high speed the drawn hitbox can trail the real one
     * by blocks; reach and aim checks for fast fights use this instead.
     */
    public static Vec3d serverPos(Entity e) {
        if (e == mc().player) return e.getPos();
        Vec3d t = e.getTrackedPosition().getPos();
        return t == null ? e.getPos() : t;
    }

    public static Box serverBox(Entity e) {
        return e.getBoundingBox().offset(serverPos(e).subtract(e.getPos()));
    }

    /** Movement per tick of {@code e}, estimated from its last two positions. */
    public static Vec3d motion(Entity e) {
        if (e == mc().player) return e.getVelocity();
        return e.getPos().subtract(e.prevX, e.prevY, e.prevZ);
    }

    public static double reachTo(Box b) {
        Vec3d eye = mc().player.getEyePos();
        return eye.distanceTo(closestPoint(b, eye));
    }

    /** Whether looking along {@code dir} hits box {@code b} within {@code range} with no block in front. */
    public static boolean rayHitsBox(Box box, Vec3d dir, double range, boolean throughWalls) {
        ClientPlayerEntity p = mc().player;
        Vec3d eye = p.getEyePos();
        Vec3d end = eye.add(dir.multiply(range));
        Optional<Vec3d> hit = box.contains(eye) ? Optional.of(eye) : box.raycast(eye, end);
        if (hit.isEmpty()) return false;
        return throughWalls || canSee(hit.get());
    }

    /** Distance from the eyes to the nearest point of the hitbox, as the server measures reach. */
    public static double reachTo(Entity e) {
        Vec3d eye = mc().player.getEyePos();
        return eye.distanceTo(closestPoint(e.getBoundingBox(), eye));
    }

    /** Where to aim on a target. */
    public static Vec3d aimPoint(Entity e, String mode) {
        Box b = e.getBoundingBox();
        Vec3d eye = mc().player.getEyePos();
        return switch (mode) {
            case "Head" -> new Vec3d((b.minX + b.maxX) / 2, b.maxY - (b.maxY - b.minY) * 0.12, (b.minZ + b.maxZ) / 2);
            case "Chest" -> new Vec3d((b.minX + b.maxX) / 2, b.minY + (b.maxY - b.minY) * 0.7, (b.minZ + b.maxZ) / 2);
            default -> {
                // nearest point, pulled slightly inside so the ray lands on the box
                Vec3d c = closestPoint(b.contract(0.06), eye);
                yield c;
            }
        };
    }

    /**
     * Live aim point for tracking: the target's hitbox at its rendered (interpolated) position,
     * pushed forward by its current movement for {@code predictTicks}, then reduced to the
     * point nearest your current line of sight ("Nearest"), the chest, or the head. Aiming at
     * the nearest point keeps corrections tiny and stops the crosshair once it's on the box.
     */
    public static Vec3d trackPoint(Entity e, float predictTicks, String mode) {
        return trackPoint(e, predictTicks, mode, false);
    }

    /** @param server aim at where the server has them rather than where they're drawn (fast fights) */
    public static Vec3d trackPoint(Entity e, float predictTicks, String mode, boolean server) {
        MinecraftClient mc = mc();
        ClientPlayerEntity p = mc.player;
        float td = mc.getRenderTickCounter().getTickDelta(true);
        Vec3d base = server ? serverPos(e) : e.getLerpedPos(td);
        Vec3d motion = motion(e);
        Vec3d shift = base.subtract(e.getPos()).add(motion.multiply(predictTicks));
        Box b = e.getBoundingBox().offset(shift);
        return switch (mode) {
            case "Head" -> new Vec3d((b.minX + b.maxX) / 2, b.maxY - (b.maxY - b.minY) * 0.12, (b.minZ + b.maxZ) / 2);
            case "Chest" -> new Vec3d((b.minX + b.maxX) / 2, b.minY + (b.maxY - b.minY) * 0.7, (b.minZ + b.maxZ) / 2);
            default -> {
                Box inner = b.contract(Math.min(0.12, (b.maxX - b.minX) * 0.3));
                Vec3d eye = p.getEyePos();
                Vec3d dir = p.getRotationVector();
                Vec3d centre = inner.getCenter();
                double t = Math.max(0, centre.subtract(eye).dotProduct(dir));
                yield closestPoint(inner, eye.add(dir.multiply(t)));
            }
        };
    }

    /** True if no block is in the way between the eyes and {@code point}. */
    public static boolean canSee(Vec3d point) {
        ClientPlayerEntity p = mc().player;
        Vec3d eye = p.getEyePos();
        BlockHitResult r = mc().world.raycast(new RaycastContext(eye, point, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
        return r.getType() == HitResult.Type.MISS;
    }

    /**
     * Whether looking along {@code dir} from the eyes hits the target's hitbox within
     * {@code range}, optionally requiring a clear line (no blocks in front of the hit).
     */
    public static boolean rayHits(Entity e, Vec3d dir, double range, boolean throughWalls) {
        ClientPlayerEntity p = mc().player;
        Vec3d eye = p.getEyePos();
        Vec3d end = eye.add(dir.multiply(range));
        Box box = e.getBoundingBox();
        Optional<Vec3d> hit = box.contains(eye) ? Optional.of(eye) : box.raycast(eye, end);
        if (hit.isEmpty()) return false;
        if (throughWalls) return true;
        return canSee(hit.get());
    }
}
