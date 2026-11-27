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

    private LivingEntity target;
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
        Combat.attack(target);
    }

    @Override
    public String getSuffix() { return "Aura"; }

    @Override
    public void onWorldChange() {
        target = null;
    }
}
