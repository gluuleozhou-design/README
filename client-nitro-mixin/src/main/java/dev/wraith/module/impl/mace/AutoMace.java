package dev.wraith.module.impl.mace;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Input;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Mace;
import dev.wraith.combat.Rotator;
import dev.wraith.combat.TargetFilter;
import dev.wraith.combat.Tracker;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;

/**
 * Mace smashes, with an attribute swap on every hit.
 * <ul>
 *   <li>Does nothing at all (no aim, no switching) unless you're really falling: past half your
 *   minimum fall and moving down.</li>
 *   <li>While you fall it puts your sword in hand (one number key, early), so its attack damage is
 *   what the server holds.</li>
 *   <li>On the contact tick it presses the mace's number key and attack together: vanilla switches,
 *   then swings, in one tick, so the hit carries your sword's damage plus the mace's smash bonus
 *   and enchantments. Your sword comes back on the next tick.</li>
 *   <li>Only swings when vanilla's own crosshair is on them (that's what makes the click hit), and
 *   smashes again in the same airtime when you've fallen far enough since the last one.</li>
 * </ul>
 */
public final class AutoMace extends Module {
    public final TargetFilter targets = new TargetFilter(true);
    public final NumberSetting minFall = add(new NumberSetting("Min fall", "Fall distance needed before smashing (vanilla needs over 1.5)", 1.6, 1.5, 20, 0.1).suffix(" blocks"));
    public final ModeSetting choose = add(new ModeSetting("Mace choice", "Smart compares Density and Breach damage for this fall and target",
            "Smart", "Smart", "Density", "Breach", "Any"));
    public final BooleanSetting attributeSwap = add(new BooleanSetting("Attribute swap", "Hold your sword while falling and swap to the mace on the hit (sword damage + mace smash)", true));
    public final BooleanSetting autoAim = add(new BooleanSetting("Auto aim", "Track the target while you're falling onto them", true));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How sharply the aim follows (10 relaxed, 20 sharp)", 24, 4, 40, 1));
    public final NumberSetting aimRange = add(new NumberSetting("Aim range", "Only aim at and hit someone this close to you", 4.5, 2.5, 8, 0.25).suffix(" blocks"));
    public final NumberSetting aimFov = add(new NumberSetting("Aim FOV", "Only lock onto targets this close to where you're already looking", 70, 10, 180, 5).suffix("\u00b0"));
    public final BooleanSetting swapBack = add(new BooleanSetting("Swap back", "Return to the slot you had before the drop once you land", true));
    public final BooleanSetting multi = add(new BooleanSetting("Multi-smash", "Smash again in the same airtime whenever you've fallen far enough since the last one", true));
    public final BooleanSetting explain = add(new BooleanSetting("Explain misses", "When a smash could have happened but didn't, say why", true));

    public final BooleanSetting readout = nitro(new BooleanSetting("Smash readout",
            "While you fall onto someone: the smash's damage by vanilla's maths for your fall so far, over their head, red when it kills", true));

    private boolean armed = true;

    /** The smash readout: called from the world render. */
    public void collectLabels() {
        if (!isEnabled() || !readout.get() || target == null || !committed()) return;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        int slot = pickMace(target);
        if (p == null || slot < 0) return;
        float dmg = Mace.expectedDamage(p.getInventory().getStack(slot), target);
        float hp = target.getHealth() + target.getAbsorptionAmount();
        var t = dev.wraith.theme.Ui.theme();
        var bb = target.getBoundingBox();
        dev.wraith.render.WorldLabels.add((bb.minX + bb.maxX) / 2, bb.maxY + 0.6, (bb.minZ + bb.maxZ) / 2, dmg >= hp ? t.danger : t.text,
                String.format(java.util.Locale.ROOT, "SMASH %.1f", dmg), dmg >= hp ? "LETHAL" : String.format(java.util.Locale.ROOT, "%.0f%% of their health", 100f * dmg / Math.max(1f, hp)));
    }
    private LivingEntity target;
    private int backSlot = -1;
    private long lastWarn, lastExplain;

    public AutoMace() {
        super("Auto Mace", "Smashes with an attribute swap on every hit, only while you fall", Category.COMBAT);
        icon(Icon.SMASH);
        sections(Section.MACE);
        inline(aimSpeed);
        targets.settings().forEach(this::add);
    }

    @Override
    protected void onDisable() {
        restore();
        target = null;
    }

    /** Mace slot to use against {@code t}, or -1. */
    public int pickMace(LivingEntity t) {
        return switch (choose.get()) {
            case "Smart" -> Mace.bestMace(t);
            case "Density" -> Mace.findMace(Enchantments.DENSITY);
            case "Breach" -> Mace.findMace(Enchantments.BREACH);
            default -> Mace.findMace(null);
        };
    }

    /** Really falling: past half the minimum drop, moving down, not gliding. */
    public boolean committed() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p != null && !p.isOnGround() && !p.isGliding() && !p.isTouchingWater() && !p.isClimbing()
                && p.getVelocity().y < -0.15 && Mace.fallen() >= minFall.tunedD() * 0.5;
    }

    /**
     * True while a smash on {@code t} is on (you're falling onto them, armed): Trigger Bot and Sword
     * Bot hold their sword hits so the mace gets the tick.
     */
    public boolean claims(Entity t) {
        // Only when a smash really goes out this tick: fall is enough, a mace is there, and
        // vanilla's crosshair is on them. Otherwise sword hits carry on as normal.
        if (!isEnabled() || !armed || target == null || (t != null && t != target)) return false;
        if (!committed() || !Mace.smashing(minFall.tunedD()) || !dev.wraith.combat.Input.aimingAt(target)) return false;
        return pickMace(target) >= 0 || Mace.isMace(MinecraftClient.getInstance().player.getMainHandStack());
    }

    /** True while you're dropping onto a target (other fall helpers should stay out of the way). */
    public boolean diving() { return isEnabled() && target != null && armed && committed(); }

    private LivingEntity nearest(double range, double fov) {
        MinecraftClient mc = MinecraftClient.getInstance();
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || !targets.valid(le)) continue;
            double d = Combat.reachTo(le);
            if (fov < 180 && Rotator.angleTo(le.getBoundingBox().getCenter()) > fov / 2) continue;
            if (d <= range && d < bestD) {
                bestD = d;
                best = le;
            }
        }
        return best;
    }

    private void restore() {
        if (backSlot >= 0 && swapBack.get()) InvUtil.selectBack(backSlot);
        backSlot = -1;
    }

    private boolean shieldJob(LivingEntity t) {
        StunSlam stun = WraithClient.get().modules().get(StunSlam.class);
        return stun.isEnabled() && (t.isBlocking() || stun.hasPending());
    }

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!autoAim.get() || mc.player == null || mc.currentScreen != null || target == null || Combat.retreating()) return;
        if (!armed || !committed() || shieldJob(target)) return; // never aim unless you're falling onto them
        if (Combat.reachTo(target) > Mace.dynamicRange(aimRange.get())) return;
        Tracker.onTarget(mc.targetedEntity == target);
        // The click on the next tick is checked against their current hitbox from your current
        // eyes: aim well inside that box (no lead: nothing moves between now and that check),
        // catching up hard when they're far off the crosshair.
        Vec3d aim = Combat.innerPoint(target);
        Tracker.request(aim, Combat.catchUpSpeed((float) aimSpeed.tunedD(), aim), true, 40);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || mc.interactionManager == null) return;
        if (p.isOnGround() || p.isTouchingWater() || p.isClimbing()) {
            armed = true;
            restore();
        }
        if (Combat.retreating() || !committed()) {
            if (!committed()) target = null;
            return;
        }
        double range = Mace.dynamicRange(aimRange.get());
        if (target != null && (!targets.valid(target) || Combat.reachTo(target) > range + 0.5)) target = null;
        if (target == null) target = nearest(range, aimFov.get());
        if (target == null || !armed || shieldJob(target)) return;

        int cur = p.getInventory().selectedSlot;
        int mace = pickMace(target);
        if (mace < 0 && Mace.isMace(p.getMainHandStack())) mace = cur;
        if (mace < 0) {
            warn("No mace in your hotbar");
            return;
        }
        // While falling: the sword in hand, ready for the attribute swap.
        int sword = Combat.findSword();
        if (attributeSwap.get() && sword >= 0 && cur != sword && !Input.aimingAt(target) && InvUtil.canSwitch(sword)) {
            if (backSlot < 0) backSlot = cur;
            InvUtil.select(sword);
            return; // the swing comes on a later tick
        }

        if (!Mace.smashing(minFall.tunedD())) return;
        if (!Input.aimingAt(target)) {
            if (Combat.reachTo(target) <= p.getEntityInteractionRange()) explain("In reach, but the crosshair isn't on them yet");
            return;
        }
        boolean hit;
        if (mace == p.getInventory().selectedSlot) {
            hit = Combat.attackRaw(target); // already holding the mace: plain smash
        } else {
            if (backSlot < 0) backSlot = cur;
            hit = Mace.swapAttack(mace, target, -1); // mace key + attack in one tick: the attribute swap
        }
        if (!hit) return;
        Mace.smashed();
        armed = multi.get();
        // the sword back next tick, ready for the next smash (or your old slot on landing)
        if (attributeSwap.get() && sword >= 0) InvUtil.selectBack(sword);
    }

    private void explain(String s) {
        long now = System.currentTimeMillis();
        if (!explain.get() || now - lastExplain < 3000) return;
        lastExplain = now;
        WraithClient.get().notifications().info("Auto Mace", s);
    }

    private void warn(String s) {
        long now = System.currentTimeMillis();
        if (now - lastWarn < 10000) return;
        lastWarn = now;
        WraithClient.get().notifications().warn("Auto Mace", s);
    }

    @Override
    public String getSuffix() { return attributeSwap.get() ? "Swap" : choose.get(); }

    @Override
    public void onWorldChange() {
        target = null;
        armed = true;
        backSlot = -1;
    }
}
