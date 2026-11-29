package dev.wraith.module.impl.combat;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Extends how far your crosshair can pick out entities and blocks. The limits are the vanilla
 * server's own: it throws away entity hits from further than about 6 blocks (your 3-block reach
 * plus its 3-block allowance) and block clicks past about 5.5 (4.5 plus 1), so reach past those
 * would only give you swings and clicks that never count.
 */
public final class Reach extends Module {
    public final NumberSetting range = add(new NumberSetting("Range", "Entity reach. 6 is the most the server itself accepts: hits from further are thrown away", 3.3, 3.0, 6.0, 0.05).suffix(" blocks"));
    public final NumberSetting blockRange = add(new NumberSetting("Block reach", "Reach for placing and breaking (vanilla 4.5; 5.5 is the most the server accepts). Crystal and anchor modules use it too", 4.5, 4.5, 5.5, 0.05).suffix(" blocks"));
    public final NumberSetting random = add(new NumberSetting("Randomize", "Varies the reach by up to this much, re-rolled every tick", 0.1, 0, 0.5, 0.01).suffix(" blocks"));
    public final BooleanSetting weaponOnly = add(new BooleanSetting("Weapon only", "Only while holding a sword or axe", false));
    public final BooleanSetting sprintOnly = add(new BooleanSetting("Only while sprinting", "Keep vanilla reach unless you're sprinting", false));

    private double current = 3.3;

    public Reach() {
        super("Reach", "Hit entities from further away", Category.COMBAT);
        icon(Icon.REACH);
        sections(Section.SWORD);
        inline(range);
    }

    @Override
    protected void onTick() {
        double r = random.get();
        current = range.get() + (r > 0 ? ThreadLocalRandom.current().nextDouble(-r, r) : 0);
    }

    /** Reach to use, or -1 to keep vanilla's. Called from a mixin. */
    public double reachOverride() {
        if (!isEnabled()) return -1;
        var p = MinecraftClient.getInstance().player;
        if (p == null) return -1;
        if (weaponOnly.get() && !dev.wraith.combat.Combat.isWeapon(p.getMainHandStack())) return -1;
        if (sprintOnly.get() && !p.isSprinting()) return -1;
        return Math.max(3.0, current);
    }

    /** Block reach to use, or -1 to keep vanilla's. Called from a mixin. */
    public double blockReachOverride() {
        if (!isEnabled() || blockRange.get() <= 4.5) return -1;
        return blockRange.get();
    }

    @Override
    public String getSuffix() { return String.format(java.util.Locale.ROOT, "%.2f", range.get()); }
}
