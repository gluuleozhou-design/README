package dev.wraith.module.impl.combat;

import dev.wraith.combat.Combat;
import dev.wraith.combat.Crits;
import dev.wraith.combat.Tracker;
import dev.wraith.combat.TargetFilter;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;

/**
 * Finds and attacks targets around you, turning your camera onto them. Hits go out as attack
 * key presses once vanilla's crosshair is on them. Blatant: reach and speed are obvious.
 */
public final class KillAura extends Module {
    public final TargetFilter targets = new TargetFilter();
    public final NumberSetting range = add(new NumberSetting("Range", "Attack reach to the target's hitbox", 3.0, 2.0, 6.0, 0.05).suffix(" blocks"));
    public final NumberSetting fov = add(new NumberSetting("FOV", "Only targets within this angle of your view", 360, 30, 360, 5).suffix("\u00b0"));
    public final NumberSetting speed = add(new NumberSetting("Aim speed", "Turn speed towards the target", 60, 10, 180, 5).suffix("\u00b0/tick"));
    public final ModeSetting aim = add(new ModeSetting("Aim point", "Where on the hitbox to aim", "Closest", "Closest", "Chest", "Head"));
    public final NumberSetting cooldown = add(new NumberSetting("Cooldown", "Attack charge needed before swinging", 0.95, 0.5, 1.0, 0.01));
    public final ModeSetting crits = add(new ModeSetting("Crits", "Off, Smart (wait for the crit while airborne) or Strict (crits only)",
            "Smart", "Off", "Smart", "Strict"));
    public final BooleanSetting walls = add(new BooleanSetting("Through walls", "Attack targets behind blocks", false));
    public final BooleanSetting weaponOnly = add(new BooleanSetting("Weapon only", "Only with a sword or axe in hand", true));
    public final BooleanSetting pauseUsing = add(new BooleanSetting("Pause while using", "Wait while you eat, drink or block", true));
    public final NumberSetting switchDelay = add(new NumberSetting("Switch delay", "Minimum time on one target before switching", 250, 0, 1000, 25).suffix(" ms"));

    public final BooleanSetting shieldSmart = nitro(new BooleanSetting("Shield smarts",
            "A raised shield facing you: an axe hit disables it (swap and back), and with no axe the sword hit is held instead of wasted on the shield", true));
    public final BooleanSetting finishLow = nitro(new BooleanSetting("Finish low targets",
            "Switch to another target in range that's nearly dead (6 HP or less) while yours is still healthy, after the switch delay", true));

    public final NumberSetting finishAt = nitro(new NumberSetting("Finish at", "Health (with absorption) at or below which another target counts as nearly dead", 6, 2, 12, 0.5).suffix(" HP")
            .visibleWhen(() -> finishLow.get()));

    private LivingEntity target;

    /** Who this module is fighting right now (ESP and Tracers mark them), or null. */
    public LivingEntity currentTarget() { return target; }
    private long targetSince;

    public KillAura() {
        super("Kill Aura", "Automatically attacks targets around you", Category.COMBAT);
        icon(Icon.AURA);
        sections(Section.SWORD);
        inline(range);
        targets.settings().forEach(this::add);
    }

    @Override
    protected void onDisable() {
        target = null;
    }

    private boolean paused(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        return p == null || Combat.retreating() || mc.currentScreen != null || mc.interactionManager == null
                || (weaponOnly.get() && !Combat.isWeapon(p.getMainHandStack()))
                || (pauseUsing.get() && p.isUsingItem());
    }

    private boolean stillValid(LivingEntity e) {
        return e != null && targets.valid(e) && Combat.reachTo(e) <= range.get() + 0.5;
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (paused(mc)) {
            target = null;
            return;
        }
        long now = System.currentTimeMillis();
        LivingEntity best = targets.best(range.get() + 0.5, fov.getFloat(), walls.get(), aim.get());
        if (!stillValid(target) || (best != null && best != target && now - targetSince >= switchDelay.tunedInt())) {
            if (best != target) targetSince = now;
            target = best;
        }
        if (finishLow.get() && target != null && target.getHealth() + target.getAbsorptionAmount() > 12f && now - targetSince >= switchDelay.tunedInt()) {
            LivingEntity low = lowest(mc);
            if (low != null && low != target) {
                target = low;
                targetSince = now;
            }
        }
        if (target == null) return;
        tryAttack(mc);
    }

    @Override
    protected void onFrame(float dt) {
        if (target != null && !paused(MinecraftClient.getInstance())) {
            Tracker.request(Combat.trackPoint(target, 1f, aim.get().equals("Closest") ? "Nearest" : aim.get()), speed.tuned() / 4f, true, 20);
        }
    }

    private void tryAttack(MinecraftClient mc) {
        if (target == null || paused(mc)) {
            return;
        }
        if (!Combat.rayHits(target, mc.player.getRotationVector(), range.get(), walls.get())) return;
        // crit timing: drops sprint on the way up, crits on the fall at any charge over 90% before you land
        if (!Crits.ready(target, crits.get(), cooldown.getFloat())) return;
        if (shieldSmart.get() && shieldFacing(mc.player, target)) {
            int axe = dev.wraith.combat.Mace.findAxe();
            if (axe >= 0 && !Combat.isAxe(mc.player.getMainHandStack())) {
                dev.wraith.combat.Mace.swapAttack(axe, target, mc.player.getInventory().selectedSlot);
                return;
            }
            if (!Combat.isAxe(mc.player.getMainHandStack())) return; // a sword into a raised shield does nothing
        }
        Combat.attack(target);
    }

    /** Their shield is up and turned towards you (it blocks a half-circle in front of them). */
    private static boolean shieldFacing(net.minecraft.client.network.ClientPlayerEntity p, LivingEntity t) {
        if (!t.isBlocking()) return false;
        net.minecraft.util.math.Vec3d toMe = p.getPos().subtract(t.getPos()).normalize();
        return toMe.dotProduct(t.getRotationVector()) > 0.0;
    }

    /** The valid target in range with the least health, if it's nearly dead. */
    private LivingEntity lowest(MinecraftClient mc) {
        LivingEntity best = null;
        float bestHp = finishAt.getFloat() + 0.01f;
        for (var e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || !targets.valid(le) || Combat.reachTo(le) > range.get()) continue;
            float hp = le.getHealth() + le.getAbsorptionAmount();
            if (hp < bestHp) { bestHp = hp; best = le; }
        }
        return best;
    }

    @Override
    public String getSuffix() { return target == null ? "Aura" : target.getName().getString(); }

    @Override
    public void onWorldChange() {
        target = null;
    }
}
