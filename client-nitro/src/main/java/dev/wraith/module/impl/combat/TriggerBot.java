package dev.wraith.module.impl.combat;

import dev.wraith.combat.Combat;
import dev.wraith.combat.Crits;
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
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Aim + trigger in one.
 * <p>
 * <b>Aim</b> locks onto one target and stays on it: in a crowd it won't flick between people,
 * it only switches when the current target is gone, out of range, or someone else has been
 * clearly better for a moment. The aim follows the target like a hand (see {@link Tracker}).
 * <p>
 * <b>Trigger</b> swings at whoever your crosshair is actually on, like vanilla would (so it
 * never hits through someone standing in front), the first tick they're within your normal
 * reach and your attack is charged. No extra reach, ever.
 */
public final class TriggerBot extends Module {
    public final TargetFilter targets = new TargetFilter(false);
    // ---- aim
    public final ModeSetting aimMode = add(new ModeSetting("Aim", "When to track: always, only while holding attack, or never", "Always", "Always", "While clicking", "Off"));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How sharply the aim follows (8 relaxed, 14 sharp, 25 very fast)", 18, 2, 40, 0.5));
    public final NumberSetting aimRange = add(new NumberSetting("Aim range", "Start tracking a target this close, so you're on them before they're in reach", 5.5, 3.0, 8.0, 0.1).suffix(" blocks"));
    public final NumberSetting fov = add(new NumberSetting("FOV", "Only lock onto targets inside this cone", 90, 20, 180, 5).suffix("\u00b0"));
    public final ModeSetting priority = add(new ModeSetting("Priority", "Who to lock onto first", "Crosshair", "Crosshair", "Distance", "Health", "Armor"));
    public final NumberSetting stick = add(new NumberSetting("Stickiness", "How much better another target must be before switching (higher = calmer in groups)", 0.35, 0, 1, 0.05));
    public final NumberSetting switchDelay = add(new NumberSetting("Switch delay", "Minimum time on one target before switching", 350, 0, 1500, 25).suffix(" ms"));
    public final NumberSetting predict = add(new NumberSetting("Prediction", "Lead moving targets by this many ticks", 1.5, 0, 3, 0.25).suffix(" ticks"));
    public final ModeSetting aimPoint = add(new ModeSetting("Aim point", "Nearest keeps corrections smallest", "Nearest", "Nearest", "Chest", "Head"));
    public final BooleanSetting vertical = add(new BooleanSetting("Vertical", "Also track up and down", true));
    // ---- trigger
    public final NumberSetting hitRange = add(new NumberSetting("Hit range", "Swing within this distance (vanilla reach is 3; slightly under leaves room for lag so reach checks never trip)", 2.95, 2.0, 3.0, 0.05).suffix(" blocks"));
    public final NumberSetting cooldown = add(new NumberSetting("Cooldown", "Attack charge to swing at (1.0 = the moment it's full)", 1.0, 0.5, 1.0, 0.01));
    public final BooleanSetting firstHit = add(new BooleanSetting("Instant first hit", "Swing the first tick a fresh target is in reach (ignores Combo timing for that hit)", true));
    public final BooleanSetting combo = add(new BooleanSetting("Combo timing", "Wait until the target can take damage again (hurt time over)", true));
    public final ModeSetting crits = add(new ModeSetting("Crits", "Off: swing when ready. Smart: crit whenever you're falling (drops sprint for the hit), otherwise swing. Strict: crits only",
            "Smart", "Off", "Smart", "Strict"));
    public final BooleanSetting punish = add(new BooleanSetting("Punish crits",
            "When they hit you: jump reset on the hit, then crit them on the way down, before your sword is even fully charged (any charge over 90% crits). No more waiting to land", true));
    public final ModeSetting hitSelect = add(new ModeSetting("Hit select",
            "Smart: when you're both charged, face to face, hold your hit a moment and let them swing first, then punish (a crit after their hit, or a free hit while they recharge). Off: always swing first",
            "Off", "Off", "Smart"));
    public final ModeSetting jumpCrits = add(new ModeSetting("Jump crits", "Jump so the swing lands as a crit. Punish: only when they can't punish the slower hit. Always: every time",
            "Off", "Off", "Punish", "Always"));
    public final NumberSetting legacyCps = add(new NumberSetting("1.8 CPS", "On 1.8 rules (no attack charge): extra clicks per second between the real hits, like a player clicking (0 = only the real hits)", 12, 0, 20, 1));
    public final NumberSetting reactMin = add(new NumberSetting("Reaction min", "Shortest delay before swinging at someone new", 0, 0, 250, 5).suffix(" ms"));
    public final NumberSetting reactMax = add(new NumberSetting("Reaction max", "Longest delay before swinging at someone new", 30, 0, 250, 5).suffix(" ms"));
    public final NumberSetting jitter = add(new NumberSetting("Timing jitter", "Random extra wait before each later swing (0 = none)", 0, 0, 60, 5).suffix(" ms"));
    public final NumberSetting missChance = add(new NumberSetting("Miss chance", "Sometimes hold a swing for a tick, like a human (0 = never)", 0, 0, 30, 1).suffix("%"));
    public final BooleanSetting attributeSwap = add(new BooleanSetting("Attribute swap", "Send hits through Attribute Swap when it applies (uses its settings, even if the module itself is off)", true));
    public final BooleanSetting requireClick = add(new BooleanSetting("Require click", "Only swing while you hold attack", false));
    public final BooleanSetting weaponOnly = add(new BooleanSetting("Weapon only", "Only with a sword or axe in hand", true));
    public final BooleanSetting skipShields = add(new BooleanSetting("Skip shields", "Don't swing a sword into a raised shield (axes still hit)", true));
    public final BooleanSetting pauseUsing = add(new BooleanSetting("Pause while using", "Wait while you eat, drink or block", true));
    public final BooleanSetting fightReport = nitro(new BooleanSetting("Fight report",
            "When a fight with a player ends: hits landed, crits, your best combo, hits taken and how long it took", true));
    private final dev.wraith.combat.MeleeLog log = new dev.wraith.combat.MeleeLog();
    public final BooleanSetting showStatus = add(new BooleanSetting("Show status", "Show in the module list what Trigger Bot is waiting for (handy when it seems to do nothing on a server)", false));

    private LivingEntity target;
    private long lockedAt, betterSince;
    private LivingEntity challenger;
    private Entity lastHitTarget;
    private long seenAt, readyAt;
    private int reaction;

    public TriggerBot() {
        super("Trigger Bot", "Locks on, tracks like a hand, and swings the instant a hit can land", Category.COMBAT);
        icon(Icon.TRIGGER);
        sections(Section.SWORD, Section.UHC, Section.POT, Section.NETH_POT, Section.MACE);
        inline(aimSpeed);
        targets.settings().forEach(this::add);
    }

    @Override
    protected void onDisable() {
        target = null;
        log.end(false, fightReport.get());
    }

    private boolean usable(ClientPlayerEntity p) {
        if (weaponOnly.get() && !Combat.isWeapon(p.getMainHandStack())) return false;
        return !(pauseUsing.get() && p.isUsingItem());
    }

    // ------------------------------------------------------------------ target lock

    /** Lower is better. */
    private double score(LivingEntity e) {
        double base = switch (priority.get()) {
            case "Distance" -> Combat.reachTo(e);
            case "Health" -> e.getHealth() + e.getAbsorptionAmount();
            case "Armor" -> e.getArmor();
            default -> Rotator.angleTo(Combat.aimPoint(e, "Chest"));
        };
        // the model's preference (Sentinel: who threatens you, Revenant: who's popping, Oblivion: who's nearly dead), in this priority's units
        double unit = priority.is("Crosshair") ? 6 : priority.is("Health") ? 2 : priority.is("Armor") ? 1.5 : 1;
        return base + dev.wraith.model.Priority.bias(e) * unit;
    }

    private boolean lockable(LivingEntity e, double fovSlack) {
        if (e == null || !targets.valid(e)) return false;
        if (Combat.reachTo(e) > aimRange.get()) return false;
        return Rotator.angleTo(Combat.aimPoint(e, "Chest")) <= fov.getFloat() / 2f * fovSlack;
    }

    private LivingEntity best() {
        MinecraftClient mc = MinecraftClient.getInstance();
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || !lockable(le, 1.0)) continue;
            if (!Combat.canSee(Combat.aimPoint(le, "Chest")) && !Combat.canSee(le.getBoundingBox().getCenter())) continue;
            double s = score(le);
            if (s < bestScore) {
                bestScore = s;
                best = le;
            }
        }
        return best;
    }

    /** Keeps the current target unless it's gone, or a challenger has been clearly better for a while. */
    private void updateLock() {
        long now = System.currentTimeMillis();
        if (!lockable(target, 1.25)) { // a little slack so it doesn't drop someone at the edge of the cone
            target = best();
            lockedAt = now;
            challenger = null;
            return;
        }
        LivingEntity b = best();
        if (b == null || b == target) {
            challenger = null;
            return;
        }
        double cur = score(target), alt = score(b);
        double margin = priority.is("Crosshair") ? 4 + stick.tunedD() * 30 : Math.abs(cur) * stick.tunedD() + 0.01;
        if (alt + margin < cur) {
            if (b != challenger) {
                challenger = b;
                betterSince = now;
            }
            if (now - betterSince >= 150 && now - lockedAt >= switchDelay.tunedInt()) {
                target = b;
                lockedAt = now;
                challenger = null;
            }
        } else {
            challenger = null;
        }
    }

    // ------------------------------------------------------------------ aim

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.currentScreen != null || !usable(p) || Combat.retreating() || dev.wraith.combat.InvUtil.handsBusy()) return;
        updateLock();
        if (target != null) dev.wraith.model.Sense.focus(target); // the models read the fight with whoever you're locked on
        if (target == null || aimMode.is("Off")) return;
        if (aimMode.is("While clicking") && !dev.wraith.combat.Keys.held(mc.options.attackKey)) return;
        Tracker.onTarget(mc.targetedEntity == target);
        Tracker.request(Combat.trackPoint(target, predict.getFloat(), aimPoint.get()), aimSpeed.tuned(), vertical.get(), 10);
    }

    // ------------------------------------------------------------------ trigger

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        log.tick(p, fightReport.get());
        if (mc.currentScreen != null) { status = "screen open"; return; }
        if (weaponOnly.get() && !Combat.isWeapon(p.getMainHandStack())) { status = "no weapon in hand"; return; }
        if (pauseUsing.get() && p.isUsingItem()) { status = "using an item"; return; }
        if (Combat.retreating()) { status = "Auto Retreat"; return; }
        if (requireClick.get() && !dev.wraith.combat.Keys.held(mc.options.attackKey)) { status = "waiting for your click"; return; }
        // Punish crits, part 1: hit on the ground -> jump the same tick (a jump reset: less knockback,
        // and it puts you in the air for the crit on the way down)
        boolean punishJump = false;
        if (punish.get() && dev.wraith.combat.Duel.hitNow() && p.isOnGround() && !p.isTouchingWater() && !p.isClimbing()) {
            dev.wraith.combat.Move.jump();
            punishJump = true;
        }
        // Jump crits: jump mid-recharge so you're falling (and charged) when the swing goes out.
        if (jumpTicks > 0) jumpTicks--;
        else if (target != null && Crits.shouldJump(target, jumpCrits.get())) {
            dev.wraith.combat.Move.jump();
            jumpTicks = 8;
        }
        LivingEntity t = underCrosshair(mc, p);
        long now = System.currentTimeMillis();
        if (t != lastSeen) {
            lastSeen = t;
            seenAt = now;
            int lo = Math.min(reactMin.tunedInt(), reactMax.tunedInt()), hi = Math.max(reactMin.tunedInt(), reactMax.tunedInt());
            reaction = lo + ThreadLocalRandom.current().nextInt(hi - lo + 1);
        }
        if (t == null) { status = whyNoTarget(mc); return; }
        double reachLimit = Math.min(hitRange.get(), p.getEntityInteractionRange());
        if (Combat.reachTo(t) > reachLimit && Combat.reachTo(Combat.serverBox(t)) > reachLimit) {
            status = String.format(java.util.Locale.ROOT, "out of reach (%.1f)", Combat.reachTo(t));
            return;
        }
        // 1.8 sword blocking only halves a hit (and everyone block-hits there): never skip it
        if (skipShields.get() && !dev.wraith.combat.Rules.legacy() && t.isBlocking() && !Combat.isAxe(p.getMainHandStack())) { status = "their shield is up"; return; }
        if (now - seenAt < reaction) { status = "reaction delay"; return; }
        boolean fresh = t != lastHitTarget;
        boolean lastChance = dev.wraith.combat.Crits.lastChance(t);
        // their hurt flash reached you a trip late and your hit reaches the server a trip late: a hit
        // counts once their hurt time is down to your round trip
        int lat = Math.max(1, Combat.pingTicks());
        boolean immune = t.hurtTime > lat;
        if (combo.get() && immune && !(firstHit.get() && fresh) && !(lastChance && t.hurtTime <= lat + 2)) {
            // 1.8 rules: keep clicking at your CPS meanwhile (those clicks do nothing, like a player's)
            if (dev.wraith.combat.Rules.legacy() && legacyCps.getInt() > 0 && System.currentTimeMillis() >= nextFiller && Combat.attackRaw(t)) {
                nextFiller = System.currentTimeMillis() + (long) (1000.0 / (legacyCps.getInt() * (0.85 + ThreadLocalRandom.current().nextDouble() * 0.3)));
                status = "clicking";
                return;
            }
            status = "combo timing";
            return;
        }
        // in the air after their hit, the crit timing runs even with Crits off: that's the punish
        boolean punishing = punish.get() && dev.wraith.combat.Duel.sinceHit() < 20 && !p.isOnGround();
        String mode = crits.is("Off") && punishing ? "Smart" : crits.get();
        if (punishJump) { status = "punish jump"; return; } // keep the charge: the punish crit goes out on the way down
        if (!dev.wraith.combat.Crits.ready(t, mode, cooldown.getFloat())) {
            status = Combat.cooldown() < cooldown.getFloat() - 0.001f ? "charging " + Math.round(Combat.cooldown() * 100) + "%" : "crit timing";
            return;
        }
        if (selectHold(p, t)) { status = "hit select"; return; }
        if (!crits.is("Off") && jumpTicks > 0 && p.isOnGround() && p.getVelocity().y <= 0) { status = "crit jump"; return; } // the crit jump is just starting
        if (jitter.getInt() > 0 && !fresh && !lastChance) { // a last-chance crit can't wait
            if (readyAt == 0) {
                readyAt = now + ThreadLocalRandom.current().nextInt(jitter.getInt() + 1);
                status = "jitter";
                return;
            }
            if (now < readyAt) { status = "jitter"; return; }
        }
        if (missChance.getInt() > 0 && ThreadLocalRandom.current().nextInt(100) < missChance.getInt()) { status = "miss chance"; return; }
        readyAt = 0;
        if (Combat.maceClaims(t)) { status = "mace smash lined up"; return; } // a mace smash is lined up: that hit is worth far more
        var swap = dev.wraith.WraithClient.get().modules().get(dev.wraith.module.impl.mace.AttributeSwap.class);
        boolean hit = attributeSwap.get() && swap.swapAttackFor(t, true) || Combat.attackRaw(t);
        if (!hit) {
            status = dev.wraith.combat.InvUtil.handsBusy() ? "hands busy (another module)"
                    : !dev.wraith.combat.Input.attackAccepted() ? "vanilla attack cooldown" : "another module swung this tick";
            return;
        }
        status = "hit";
        log.swing(p, t);
        lastHitTarget = t;
    }

    /** Why there's nobody to swing at under the crosshair. */
    private String whyNoTarget(MinecraftClient mc) {
        Entity looked = mc.targetedEntity;
        if (looked != null) {
            if (looked instanceof LivingEntity && !(looked instanceof net.minecraft.entity.decoration.ArmorStandEntity)) {
                return "crosshair on " + looked.getName().getString() + " (not a target)";
            }
            return "crosshair on " + looked.getType().getName().getString(); // armor stand, interaction box...
        }
        if (target != null) return "aiming at " + target.getName().getString();
        return "no target";
    }

    /** What's stopping the trigger right now (Diagnostics and the "Show status" suffix). */
    public String status() { return isEnabled() ? status : "off"; }

    private String status = "idle";

    private LivingEntity lastSeen;
    private int jumpTicks, held;
    private long nextFiller;

    /**
     * Hit select: both charged, face to face, nobody comboing: hold the swing a few ticks and let
     * them commit first. If they swing and hit you, the punish crit answers; if they swing and
     * miss, your hit lands while they recharge. Never more than 4 ticks at a time.
     */
    private boolean selectHold(ClientPlayerEntity p, LivingEntity t) {
        if (!hitSelect.is("Smart") || !(t instanceof PlayerEntity) || !p.isOnGround()) {
            held = 0;
            return false;
        }
        boolean standoff = dev.wraith.combat.Duel.theirCharge(t) >= 0.9f && dev.wraith.combat.Duel.facingMe(t)
                && dev.wraith.combat.Duel.sinceOwnHit() > 12 && dev.wraith.combat.Duel.sinceHit() > 12 && t.hurtTime == 0;
        if (standoff && held < 4) {
            held++;
            return true;
        }
        if (!standoff) held = 0;
        return false;
    }

    /**
     * Who the crosshair is on right now, like vanilla's crosshair: the first entity along your
     * view. Only if nothing else is in the way does it accept the locked target's real (server)
     * hitbox, which can be ahead of the drawn one when they're knocked around.
     */
    private LivingEntity underCrosshair(MinecraftClient mc, ClientPlayerEntity p) {
        double range = p.getEntityInteractionRange();
        Entity looked = mc.targetedEntity;
        if (looked != null) {
            return looked instanceof LivingEntity le && targets.valid(le) ? le : null; // someone (or something) is in front
        }
        if (target != null && targets.valid(target)) {
            Box server = Combat.serverBox(target);
            if (Combat.rayHitsBox(server, p.getRotationVector(), range, false)) return target;
        }
        return null;
    }

    @Override
    public String getSuffix() {
        if (showStatus.get()) return status;
        return target instanceof PlayerEntity pl ? pl.getName().getString() : aimMode.is("Off") ? "Trigger" : null;
    }

    @Override
    public void onWorldChange() {
        log.reset();
        target = null;
        challenger = null;
        lastHitTarget = null;
        lastSeen = null;
        readyAt = 0;
    }
}
