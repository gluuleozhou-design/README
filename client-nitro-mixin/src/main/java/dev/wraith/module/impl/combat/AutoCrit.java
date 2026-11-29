package dev.wraith.module.impl.combat;

import dev.wraith.combat.Combat;
import dev.wraith.combat.Crits;
import dev.wraith.combat.Move;
import dev.wraith.combat.TargetFilter;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;

/**
 * Jumps for crits at the right moment: mid-recharge, so you start falling just as your sword is
 * charged again. Punish only jumps when they can't make you pay for the slower hit (eating,
 * drinking, webbed, slowed, standing still, shield on cooldown, nearly dead); Always jumps
 * whenever someone is in reach. Pair with Trigger Bot (it waits for the falling crit) or click
 * yourself.
 */
public final class AutoCrit extends Module {
    public final TargetFilter targets = new TargetFilter(false);
    public final ModeSetting mode = add(new ModeSetting("Mode", "Punish: only when they're vulnerable. Always: every time they're in reach", "Punish", "Punish", "Always"));

    public final BooleanSetting smartSkip = nitro(new BooleanSetting("Smart skip",
            "No crit jumps where they can't work: a ceiling right above you, a cobweb, water or a ladder", true));

    private int cooldownTicks;

    public AutoCrit() {
        super("Auto Crit", "Jumps for crits when they line up with your sword", Category.COMBAT);
        icon(Icon.SPARK);
        sections(Section.SWORD, Section.UHC, Section.POT, Section.NETH_POT);

        targets.settings().forEach(this::add);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || Combat.retreating()) return;
        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }
        if (!Combat.isWeapon(p.getMainHandStack())) return;
        LivingEntity t = targets.best(p.getEntityInteractionRange() + 0.8, 120f, false, "Chest");
        String m = mode.get();
        if (dev.wraith.model.Sense.active() && dev.wraith.model.Sense.doc().critAlways) m = "Always";
        if (smartSkip.get() && (JumpReset.jumpUseless(p) || p.isTouchingWater() || p.isClimbing())) return;
        if (Crits.shouldJump(t, m)) {
            Move.jump();
            cooldownTicks = 8; // one jump at a time
        }
    }

    @Override
    public String getSuffix() { return mode.get(); }
}
