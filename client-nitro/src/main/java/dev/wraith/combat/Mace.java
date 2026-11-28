package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Mace helpers: finding weapons and same-tick swap attacks. */
public final class Mace {
    private Mace() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    public static boolean isMace(ItemStack s) { return s != null && s.isOf(Items.MACE); }

    public static boolean has(ItemStack s, RegistryKey<Enchantment> key) {
        if (s == null || s.isEmpty()) return false;
        for (RegistryEntry<Enchantment> e : s.getEnchantments().getEnchantments()) {
            if (e.matchesKey(key)) return true;
        }
        return false;
    }

    public static int level(ItemStack s, RegistryKey<Enchantment> key) {
        if (s == null || s.isEmpty()) return 0;
        var comp = s.getEnchantments();
        for (RegistryEntry<Enchantment> e : comp.getEnchantments()) {
            if (e.matchesKey(key)) return comp.getLevel(e);
        }
        return 0;
    }

    /** Vanilla's mace smash bonus for a fall of {@code fall} blocks (before Density). */
    public static float smashBonus(float fall) {
        if (fall <= 1.5f) return 0f;
        if (fall <= 3f) return 4f * fall;
        if (fall <= 8f) return 12f + 2f * (fall - 3f);
        return 22f + fall - 8f;
    }

    /**
     * Expected damage of swinging {@code mace} at {@code target} right now, after armour.
     * Base damage comes from what you're holding (the server still uses its attributes when the
     * swap and swing land in the same tick); Density adds 0.5 per level per block fallen;
     * Breach lowers the target's armour effectiveness by 15% per level. Protection is left out
     * because it scales every mace equally and can't change which one wins.
     */
    public static float expectedDamage(ItemStack mace, LivingEntity target) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return 0f;
        float fall = fallen();
        float cd = p.getAttackCooldownProgress(0.5f);
        float base = (float) p.getAttributeValue(EntityAttributes.ATTACK_DAMAGE) * (0.2f + cd * cd * 0.8f);
        if (Combat.canCrit()) base *= 1.5f;
        float raw = base + smashBonus(fall) + 0.5f * level(mace, net.minecraft.enchantment.Enchantments.DENSITY) * (fall > 1.5f ? fall : 0f);
        float armor = target.getArmor();
        float toughness = (float) target.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS);
        float f = 2f + toughness / 4f;
        float g = Math.max(armor * 0.2f, Math.min(armor - raw / f, 20f));
        float effectiveness = Math.max(0f, Math.min(1f, g / 25f - 0.15f * level(mace, net.minecraft.enchantment.Enchantments.BREACH)));
        return raw * (1f - effectiveness);
    }

    /** Hotbar slot of the mace that would hit {@code target} hardest right now, or -1. */
    public static int bestMace(LivingEntity target) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return -1;
        int best = -1;
        float bestDmg = -1f;
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (!isMace(s)) continue;
            float d = expectedDamage(s, target);
            if (d > bestDmg + 0.01f || (Math.abs(d - bestDmg) <= 0.01f && i == p.getInventory().selectedSlot)) {
                bestDmg = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * Whether {@code target} is in reach and under your view direction. Checked geometrically
     * each tick rather than from the crosshair, so fast falls don't skip the window.
     */
    public static boolean inStrike(Entity target, boolean needLook) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return false;
        double range = p.getEntityInteractionRange();
        if (Combat.reachTo(target) > range) return false;
        if (!needLook) return Combat.canSee(target.getBoundingBox().getCenter()) || Combat.canSee(Combat.closestPoint(target.getBoundingBox(), p.getEyePos()));
        return Combat.rayHits(target, p.getRotationVector(), range, false);
    }

    /** Whether the next movement tick will put you on the ground (so this is the last airborne tick). */
    public static boolean landingNext() {
        ClientPlayerEntity p = mc().player;
        if (p == null || p.isOnGround()) return false;
        // Checked at tick start, before this tick's movement: will this tick's move land us?
        double vy = p.getVelocity().y;
        return !mc().world.isSpaceEmpty(p, p.getBoundingBox().offset(0, Math.min(vy, -0.05), 0), false);
    }

    /**
     * Ready to strike: within reach now, or about to land and only just out of reach (the hit
     * would otherwise be lost to the landing).
     */
    public static boolean strikeReady(Entity target, double landingBonus) {
        return strikeReady(target, landingBonus, 0);
    }

    /**
     * Ready to strike, judged on the target's server position: in reach now; about to land just
     * out of reach; or (fast dives / both falling) about to fly past them inside this tick, so
     * there will be no tick boundary where they're in reach at all.
     */
    public static boolean strikeReady(Entity target, double landingBonus, double passBonus) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return false;
        Box box = Combat.serverBox(target);
        double reach = Combat.reachTo(box), range = p.getEntityInteractionRange();
        if (reach <= range) return true;
        if (landingNext() && reach <= range + landingBonus) return true;
        if (passBonus <= 0 || reach > range + passBonus) return false;
        // Sweep this tick's relative movement: do we come within reach mid-tick and leave again?
        Vec3d rel = Combat.motion(target).subtract(p.getVelocity());
        double best = reach;
        for (int i = 1; i <= 4; i++) best = Math.min(best, Combat.reachTo(box.offset(rel.multiply(i / 4.0))));
        double next = Combat.reachTo(box.offset(rel));
        return best <= range && next > best + 1e-3;
    }

    /** Falling (or about to) without gliding: smash conditions are building up. */
    public static boolean descending() {
        ClientPlayerEntity p = mc().player;
        return p != null && !p.isOnGround() && !p.isGliding() && (fallen() > 0.5f || p.getVelocity().y < -0.3);
    }

    /** Hotbar slot of a mace, preferring one with {@code prefer} (may be null), or -1. */
    public static int findMace(RegistryKey<Enchantment> prefer) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return -1;
        int any = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (!isMace(s)) continue;
            if (prefer == null || has(s, prefer)) return i;
            if (any < 0) any = i;
        }
        return any;
    }

    public static int findAxe() {
        ClientPlayerEntity p = mc().player;
        if (p == null) return -1;
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).getItem() instanceof AxeItem) return i;
        return -1;
    }

    private static double apexY = Double.NaN;
    private static boolean afterSmash;

    /** Tracks the highest point since you last stood on something (called at tick start). */
    public static void trackFall() {
        ClientPlayerEntity p = mc().player;
        if (p == null) {
            apexY = Double.NaN;
            return;
        }
        if (p.isOnGround() || p.isTouchingWater() || p.isClimbing() || p.isGliding() || Double.isNaN(apexY)) {
            apexY = p.getY();
            afterSmash = false;
        } else {
            apexY = Math.max(apexY, p.getY());
        }
    }

    /**
     * Aim range that grows with your fall speed: on a fast dive the target comes into reach in a
     * tick or two, so tracking has to start a little earlier to be on them in time.
     */
    public static double dynamicRange(double base) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return base;
        double vy = -p.getVelocity().y;
        return base + MathHelper.clamp(vy * 1.6, 0, 3.0);
    }

    /**
     * A smash resets your fall on the server (and bounces you). Start counting again from here,
     * so a second smash in the same airtime only goes out once you've really fallen again.
     */
    public static void smashed() {
        ClientPlayerEntity p = mc().player;
        if (p == null) return;
        apexY = p.getY();
        afterSmash = true;
    }

    /** Distance fallen: the larger of vanilla's counter and the drop from your highest point. */
    public static float fallen() {
        ClientPlayerEntity p = mc().player;
        if (p == null) return 0f;
        double drop = Double.isNaN(apexY) ? 0 : apexY - p.getY();
        // after a smash your client's counter is stale (the server reset it): trust the drop only
        return afterSmash ? (float) Math.max(0, drop) : (float) Math.max(p.fallDistance, drop);
    }

    /** Falling far enough for a smash attack (vanilla needs more than 1.5 blocks). */
    public static boolean smashing(double minFall) {
        ClientPlayerEntity p = mc().player;
        return p != null && !p.isOnGround() && !p.isGliding() && p.getVelocity().y < 0 && fallen() >= Math.max(1.5f, (float) minFall);
    }

    /**
     * Selects {@code slot}, attacks, and selects {@code back} again, all before the server's
     * next tick. The selected-slot packet goes out with the attack, so the server swings the
     * item in {@code slot}.
     */
    /**
     * @return false if the switch can't happen this tick (vanilla-possible limits): try again next tick
     */
    public static boolean swapAttack(int slot, Entity target, int back) {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.interactionManager == null || slot < 0) return false;
        if (!InvUtil.canSwitch(slot) || !Input.aimingAt(target) || !Combat.canAttackNow() || !Input.attackAccepted()
                || InvUtil.handsBusy()) return false; // never a switch without its hit
        InvUtil.select(slot);          // number key
        if (mc.player.getInventory().selectedSlot != slot) return false; // the number key didn't go in: no hit with the wrong item
        if (!Combat.attackRaw(target)) return false; // attack key: vanilla switches first, then swings
        // Switch back: same tick when limits allow it, otherwise first thing next tick.
        if (back >= 0 && back != slot) InvUtil.selectBack(back);
        return true;
    }
}
