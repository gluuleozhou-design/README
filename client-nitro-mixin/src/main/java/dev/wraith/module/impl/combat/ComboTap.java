package dev.wraith.module.impl.combat;

import dev.wraith.combat.Move;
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

import java.util.concurrent.ThreadLocalRandom;

/**
 * Sprint resets after your hits, so every hit of a combo carries sprint knockback.
 * <ul>
 *   <li>W-tap: lets go of forward for a tick or two, then sprints again.</li>
 *   <li>S-tap: taps back as well, which also opens a little space so they can't trade.</li>
 * </ul>
 * Works with your own clicks and with Trigger Bot or Sword Bot, through your movement keys.
 */
public final class ComboTap extends Module {
    public final ModeSetting mode = add(new ModeSetting("Mode",
            "W-tap: the next hit knocks back too. S-tap: also steps out of their reach. Smart: S-tap when they could trade (charged, facing you, close), W-tap otherwise",
            "Smart", "W-Tap", "S-Tap", "Smart"));
    public final NumberSetting length = add(new NumberSetting("Tap length", "How long forward stays released", 2, 1, 5, 1).suffix(" ticks"));
    public final NumberSetting delay = add(new NumberSetting("Delay", "Ticks after the hit before the tap", 0, 0, 3, 1).suffix(" ticks"));
    public final NumberSetting chance = add(new NumberSetting("Chance", "How often to tap after a hit", 100, 10, 100, 5).suffix("%"));

    public final BooleanSetting edgeGuard = nitro(new BooleanSetting("Edge guard",
            "An S-tap that would back you off a ledge, into lava or the void becomes a W-tap instead", true));

    private int due = -1;
    private boolean dueBack;

    public ComboTap() {
        super("Combo Tap", "W-tap or S-tap after each hit for knockback combos", Category.COMBAT);
        icon(Icon.TAP);
        sections(Section.SWORD, Section.UHC, Section.POT, Section.NETH_POT);

    }

    /** Your hit just went out. */
    public void onHit(Entity target, boolean wasSprinting) {
        if (!isEnabled() || !(target instanceof LivingEntity)) return;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null || !wasSprinting) return; // a non-sprint hit has nothing to reset
        if (ThreadLocalRandom.current().nextInt(100) >= chance.tunedInt()) return;
        LivingEntity t = (LivingEntity) target;
        boolean trade = dev.wraith.combat.Duel.facingMe(t) && dev.wraith.combat.Duel.theirCharge(t) >= 0.7f && t.distanceTo(p) < 3.8;
        dueBack = mode.is("S-Tap") || (mode.is("Smart") && trade);
        if (dueBack && edgeGuard.get()) {
            net.minecraft.util.math.Vec3d look = p.getRotationVector();
            if (Move.unsafe(new net.minecraft.util.math.Vec3d(-look.x, 0, -look.z), 1.6, 3)) dueBack = false;
        }
        due = delay.getInt();
    }

    @Override
    protected void onPreTick() {
        if (due < 0) return;
        if (due-- > 0) return;
        Move.tap(dueBack, length.getInt());
        due = -1;
    }

    /** Sword Bot asks for the same tap after its own hits. */
    public String tapMode() { return isEnabled() ? mode.get() : "Off"; }

    @Override
    public String getSuffix() { return mode.get(); }

    @Override
    public void onWorldChange() { due = -1; }
}
