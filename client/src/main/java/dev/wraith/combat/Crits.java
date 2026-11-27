package dev.wraith.combat;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.util.math.BlockPos;

/**
 * When jumping for a crit is worth it, and when to jump so the crit lines up with your sword
 * being charged. From the jump to the first tick you're falling takes about 7 ticks; a sword
 * recharges in about 12.5, so the jump goes in around the middle of the recharge and the swing
 * lands at the top of both.
 */
public final class Crits {
    private Crits() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    /**
     * They can't punish a slow hit right now: they just swung (their weapon is still recharging),
     * eating, drinking, stuck, slowed, or their shield is down.
     */
    public static boolean vulnerable(LivingEntity t) {
        if (!Rules.legacy() && Duel.sinceSwing(t) < 12 && Duel.theirCharge(t) < 0.5f) return true; // they just swung: your crit can't be traded
        if (t.isUsingItem() && !t.isBlocking()) return true;               // eating or drinking
        BlockPos feet = t.getBlockPos();
        if (mc().world.getBlockState(feet).isOf(Blocks.COBWEB)) return true; // webbed
        if (t.hasStatusEffect(StatusEffects.SLOWNESS)) return true;
        return System.currentTimeMillis() - Combat.lastShieldBreak < 4000;   // shield on cooldown
    }

    private static int riseWait;

    private static boolean critExceptSprint(ClientPlayerEntity p) {
        return p.fallDistance > 0f && !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater()
                && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.hasVehicle();
    }

    /** How far your reach will be from {@code t} in {@code ticks} (you falling with drag, them carrying on). */
    private static double reachIn(ClientPlayerEntity p, LivingEntity t, int ticks) {
        net.minecraft.util.math.Vec3d me = Duel.myPosIn(p, ticks).add(0, p.getStandingEyeHeight(), 0);
        net.minecraft.util.math.Box box = Combat.serverBox(t).offset(Combat.motion(t).multiply(ticks));
        return me.distanceTo(Combat.closestPoint(box, me));
    }

    /**
     * Swing now? The timing for sword hits when everything else (crosshair, reach, their hurt time)
     * says go, including the charge. {@code mode}: Off (swing at {@code want} charge), Smart (crit
     * when you're in the air, otherwise swing), Strict (crits only).
     * <ul>
     *   <li>Rising (jumped, or knocked up by their hit): if they'll still be in reach when you start
     *   falling, wait for the fall and drop sprint already, so the crit goes out on the first falling
     *   tick. If they'll be gone by then, take the hit now.</li>
     *   <li>Falling: a crit needs more than 90% charge, not 100%. With full charge it goes at once;
     *   otherwise it waits for more charge, but never past the tick before you land or the tick they'd
     *   leave your reach: a punish crit at 92% beats a full-charge hit back on the ground.</li>
     * </ul>
     */
    public static boolean ready(LivingEntity t, String mode, float want) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return false;
        float c = Combat.cooldown();
        if (mode.equals("Off")) return c >= want - 0.001f;
        boolean air = !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater() && !p.hasVehicle();
        double range = p.getEntityInteractionRange() - 0.1;
        if (!air) {
            if (mode.equals("Strict")) return false;
            if (c < want - 0.001f) return false;
            // on the ground holding jump: the crit jump is about to start, keep the hit for it
            if (mc().options.jumpKey.isPressed() && !p.isTouchingWater() && !p.isClimbing()) return ++riseWait > 12;
            riseWait = 0;
            return true;
        }
        riseWait = 0;
        int land = Duel.ticksToLand(p);
        if (p.getVelocity().y > 0) {
            int apex = Duel.ticksToApex(p);
            boolean staysInReach = t == null || reachIn(p, t, apex + 1) <= range;
            if (staysInReach && land > apex + 1) {
                // a W-tap just before the top of the jump: not sprinting by the first falling tick, so
                // the crit goes out then (1.8 crits don't care about sprinting)
                if (!Rules.legacy() && apex <= 1 && Combat.serverSprinting()) Combat.sprintReset(3);
                return false;
            }
            return !mode.equals("Strict") && c >= want - 0.001f; // they'd be out of reach by then: hit now
        }
        if (!critExceptSprint(p)) return !mode.equals("Strict") && c >= want - 0.001f;
        boolean lastChance = land <= 1 || (t != null && reachIn(p, t, 1) > range);
        if (Combat.serverSprinting() && !Rules.legacy()) {
            Combat.sprintReset(2); // the next packet says "not sprinting"
            return lastChance && !mode.equals("Strict") && c >= want - 0.001f; // no time left for the crit: a plain hit
        }
        if (c >= want - 0.001f) return true;            // full crit
        return c > 0.91f && lastChance;                 // the crit at this charge, before the chance is gone
    }

    /** About to land or lose them: the hit can't wait for anything else. */
    public static boolean lastChance(LivingEntity t) {
        ClientPlayerEntity p = mc().player;
        if (p == null || p.isOnGround()) return false;
        return Duel.ticksToLand(p) <= 1 || (t != null && reachIn(p, t, 1) > p.getEntityInteractionRange() - 0.1);
    }

    /**
     * Should you jump now for a crit on {@code t}? {@code mode}: "Off", "Punish" (only when they're
     * vulnerable) or "Always".
     */
    private static long lastJumpAt;

    public static boolean shouldJump(LivingEntity t, String mode) {
        if (t == null || mode.equals("Off")) return false;
        // One crit jump per hit: no new jump until you've swung since the last one (or 1.5 s
        // passed), so it never turns into constant hopping.
        long now = System.currentTimeMillis();
        if (lastJumpAt > Combat.lastAttackAt && now - lastJumpAt < 1500) return false;
        ClientPlayerEntity p = mc().player;
        if (p == null || !p.isOnGround() || p.isTouchingWater() || p.isClimbing() || p.hasVehicle()) return false;
        if (p.hasStatusEffect(StatusEffects.BLINDNESS) || p.isUsingItem()) return false;
        if (mc().world.getBlockState(p.getBlockPos()).isOf(Blocks.COBWEB)) return false;
        if (!mc().world.getBlockState(p.getBlockPos().up(2)).isAir()) return false; // low ceiling: the jump would be cut short
        double reach = Combat.reachTo(t);
        if (mode.equals("Punish") && !vulnerable(t)) return false;
        if (reach > p.getEntityInteractionRange() + 1.2) return false;          // only when the hit is really coming
        // a jump's hit crits on ticks 7 to 11 after it: jump when the sword is charged inside that
        // window (a tick to spare either side), with them still in reach then
        float full = Rules.legacy() ? 1f : SwordMath.fullTicks(p.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.ATTACK_SPEED));
        int ready = Rules.legacy() ? 0 : SwordMath.ticksUntil(Combat.cooldown(), 1f, full);
        int[] w = SwordMath.critWindow(0);
        if (w == null) return false;
        if (!Rules.legacy() && (ready < w[0] - 2 || ready > w[1] - 2)) return false;
        int at = Math.max(ready, w[0]);
        if (reachIn(p, t, at) > p.getEntityInteractionRange() + 0.4) return false; // they'd be gone by then
        lastJumpAt = now;
        return true;
    }
}
