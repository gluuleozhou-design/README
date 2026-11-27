package dev.wraith.combat;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MaceItem;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

import java.util.HashMap;
import java.util.Map;

/**
 * Reading a sword fight, shared by Trigger Bot, Sword Bot and Auto Crit.
 * <ul>
 *   <li><b>Their swing</b>: when each nearby player last swung, and so how charged their weapon
 *   is now (a sword recharges in ~12.5 ticks, an axe in 20). Right after they swing they can't
 *   answer a hit properly: that's the moment to hit, and to crit.</li>
 *   <li><b>Your hits taken</b>: the tick someone actually hit you (hurt flash plus a swing in
 *   reach), for jump resets and punish crits.</li>
 *   <li><b>Your air time</b>: ticks until you start falling and until you land, simulated with
 *   vanilla's gravity and drag against the ground below you.</li>
 * </ul>
 */
public final class Duel {
    private Duel() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    private static int tick;
    private static final Map<Integer, Integer> swingAt = new HashMap<>();
    private static final Map<Integer, Integer> swingTicksSeen = new HashMap<>();
    private static final Map<Integer, Boolean> wasSwinging = new HashMap<>();
    private static int lastHurt, hitAt = -100, comboTaken;
    private static int lastOwnHit = -100;

    /** Start of every tick. */
    public static void tick() {
        tick++;
        MinecraftClient mc = mc();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || e == p || e.squaredDistanceTo(p) > 24 * 24) continue;
            int id = e.getId();
            boolean swinging = le.handSwinging;
            int t = le.handSwingTicks;
            Integer prevT = swingTicksSeen.get(id);
            Boolean was = wasSwinging.get(id);
            // a new swing: it just started, or restarted mid-animation (its tick counter went back)
            if (swinging && (was == null || !was || (prevT != null && t < prevT))) swingAt.put(id, tick);
            swingTicksSeen.put(id, t);
            wasSwinging.put(id, swinging);
        }
        if (tick % 200 == 0) {
            swingAt.values().removeIf(v -> tick - v > 400);
            swingTicksSeen.keySet().retainAll(swingAt.keySet());
            wasSwinging.keySet().retainAll(swingAt.keySet());
        }
        // a melee hit on you this tick?
        if (p.hurtTime > lastHurt && p.hurtTime >= 9 && swingNearby(p)) {
            comboTaken = tick - hitAt < 20 && lastOwnHit < hitAt ? comboTaken + 1 : 1;
            hitAt = tick;
        }
        lastHurt = p.hurtTime;
        checkPendingHit();
    }

    /** Called when one of your hits goes out. */
    public static void ownHit(LivingEntity t) {
        lastOwnHit = tick;
        comboTaken = 0;
        // the server should show this hit (their hurt flash) within your ping, unless they're still
        // immune from the last one, blocking, or in creative
        boolean exempt = t.hurtTime > 1 || t.isBlocking()
                || (t instanceof net.minecraft.entity.player.PlayerEntity pl && (pl.isCreative() || pl.isSpectator()));
        if (!exempt) {
            pendingId = t.getId();
            pendingAt = tick;
        }
    }

    // ------------------------------------------------------------------ did the server count your hits?

    private static final boolean[] hitLog = new boolean[20];
    private static int hitLogCount, hitLogPos, pendingId = -1, pendingAt;

    private static void logHit(boolean landed) {
        hitLog[hitLogPos] = landed;
        hitLogPos = (hitLogPos + 1) % hitLog.length;
        hitLogCount = Math.min(hitLog.length, hitLogCount + 1);
    }

    private static void checkPendingHit() {
        if (pendingId < 0) return;
        Entity e = mc().world.getEntityById(pendingId);
        if (!(e instanceof LivingEntity le) || e.isRemoved()) {
            pendingId = -1; // gone (or dead): can't tell
        } else if (le.hurtTime >= 8 || le.getHealth() <= 0f) {
            logHit(true);
            pendingId = -1;
        } else if (tick - pendingAt > Combat.pingTicks() + 6) {
            logHit(false); // no hurt flash: the server didn't count it
            pendingId = -1;
        }
    }

    /** Your recent hits (up to 20) that were checked. */
    public static int hitsChecked() { return hitLogCount; }

    /** How many of those the server never showed as a hit. */
    public static int hitsIgnored() {
        int n = 0;
        for (int i = 0; i < hitLogCount; i++) if (!hitLog[i]) n++;
        return n;
    }

    private static boolean swingNearby(ClientPlayerEntity p) {
        for (Entity e : mc().world.getEntities()) {
            if (e == p || !(e instanceof LivingEntity le) || !le.isAlive() || le.squaredDistanceTo(p) > 36) continue;
            if (le.handSwinging) return true;
        }
        return false;
    }

    /** Someone hit you this very tick. */
    public static boolean hitNow() { return hitAt == tick; }

    /** Ticks since someone last hit you. */
    public static int sinceHit() { return tick - hitAt; }

    /** Hits taken in a row without hitting back (being comboed). */
    public static int comboTaken() { return tick - hitAt > 20 ? 0 : comboTaken; }

    /** Ticks since your own last hit. */
    public static int sinceOwnHit() { return tick - lastOwnHit; }

    /** Ticks since {@code e} last swung (a large number if never seen). */
    public static int sinceSwing(LivingEntity e) {
        Integer at = swingAt.get(e.getId());
        return at == null ? 1000 : tick - at;
    }

    /** Ticks a full charge takes for what {@code e} holds (sword 12.5, axe 20, mace 33, hand 5). */
    public static float chargeTicks(LivingEntity e) {
        ItemStack s = e.getMainHandStack();
        float t;
        if (s.getItem() instanceof AxeItem) t = 20f;
        else if (s.getItem() instanceof MaceItem) t = 33.3f;
        else if (Combat.isWeapon(s)) t = 12.5f;
        else if (s.isEmpty()) t = 5f;
        else t = 5f;
        var haste = e.getStatusEffect(StatusEffects.HASTE);
        if (haste != null) t /= 1f + 0.1f * (haste.getAmplifier() + 1);
        var fatigue = e.getStatusEffect(StatusEffects.MINING_FATIGUE);
        if (fatigue != null) t *= 1f + 0.1f * (fatigue.getAmplifier() + 1);
        return t;
    }

    /** Their weapon's charge right now, 0-1, from when they last swung. */
    public static float theirCharge(LivingEntity e) {
        if (Rules.legacy()) return 1f; // 1.8 combat: their next hit is always a full one
        return Math.min(1f, sinceSwing(e) / chargeTicks(e));
    }

    /** They're looking at you (within about 25 degrees). */
    public static boolean facingMe(LivingEntity e) {
        ClientPlayerEntity p = mc().player;
        Vec3d to = p.getEyePos().subtract(e.getEyePos()).normalize();
        return e.getRotationVector().dotProduct(to) > 0.9;
    }

    /** They hold an axe (it would take a shield down). */
    public static boolean holdsAxe(LivingEntity e) { return e.getMainHandStack().getItem() instanceof AxeItem; }

    // ------------------------------------------------------------------ your air time

    /** Ticks until your upward motion runs out (0 if you're already falling or on the ground). */
    public static int ticksToApex(ClientPlayerEntity p) {
        if (p.isOnGround()) return 0;
        double vy = p.getVelocity().y;
        int n = 0;
        while (vy > 0 && n < 30) {
            vy = (vy - 0.08) * 0.98;
            n++;
        }
        return n;
    }

    /** Ticks until you land (vanilla gravity and drag, against the first solid ground below you). */
    public static int ticksToLand(ClientPlayerEntity p) {
        if (p.isOnGround()) return 0;
        double ground = groundBelow(p);
        double y = p.getY(), vy = p.getVelocity().y;
        for (int n = 1; n <= 60; n++) {
            vy = (vy - 0.08) * 0.98;
            y += vy;
            if (y <= ground) return n;
        }
        return 60;
    }

    private static double groundBelow(ClientPlayerEntity p) {
        var w = mc().world;
        BlockPos at = p.getBlockPos();
        for (int i = 0; i < 40; i++) {
            BlockPos b = at.down(i);
            BlockState st = w.getBlockState(b);
            VoxelShape sh = st.getCollisionShape(w, b);
            if (!sh.isEmpty()) {
                double top = b.getY() + sh.getMax(net.minecraft.util.math.Direction.Axis.Y);
                if (top <= p.getY() + 0.01) return top;
            }
        }
        return p.getY() - 40;
    }

    /** Where you'll be (feet) in {@code ticks}, air drag only (no input). */
    public static Vec3d myPosIn(ClientPlayerEntity p, int ticks) {
        Vec3d pos = p.getPos(), v = p.getVelocity();
        for (int i = 0; i < ticks; i++) {
            v = new Vec3d(v.x * 0.91, (v.y - 0.08) * 0.98, v.z * 0.91);
            pos = pos.add(v);
        }
        return pos;
    }

    public static void reset() {
        swingAt.clear();
        swingTicksSeen.clear();
        wasSwinging.clear();
        hitAt = -100;
        lastOwnHit = -100;
        comboTaken = 0;
        lastHurt = 0;
        pendingId = -1;
    }
}
