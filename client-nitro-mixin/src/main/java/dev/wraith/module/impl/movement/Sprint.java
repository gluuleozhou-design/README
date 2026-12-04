package dev.wraith.module.impl.movement;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;

/**
 * Holds your sprint key for you (a real key-down event, like your finger), exactly like vanilla's
 * "Toggle sprint" option: you sprint whenever you could sprint by hand, and never when you couldn't.
 */
public final class Sprint extends Module {
    public final BooleanSetting smartHold = nitro(new BooleanSetting("Smart hold",
            "Only hold sprint while you're walking forward and could sprint (more than 3 food), and let go otherwise", true));
    public final BooleanSetting notInWater = nitro(new BooleanSetting("Not in water", "Let go in water so you don't start swimming by surprise", false));

    private boolean holding;

    public Sprint() {
        super("Sprint", "Always sprints when you could (like toggle sprint)", Category.MOVEMENT);
        icon(Icon.DOUBLE_CHEVRON);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || dev.wraith.combat.Combat.sprintResetActive()) return;
        boolean want = true;
        if (smartHold.get()) {
            boolean forward = dev.wraith.combat.Keys.held(mc.options.forwardKey);
            boolean fed = p.getHungerManager().getFoodLevel() > 6 || p.getAbilities().allowFlying; // vanilla: no sprinting at 6 food or less
            want = forward && fed && !p.isUsingItem();
        }
        if (notInWater.get() && (p.isTouchingWater() || p.isSubmergedInWater())) want = false;
        if (want) {
            dev.wraith.combat.Input.hold(mc.options.sprintKey, true); // nothing sent if it's already held (or toggled on)
            holding = true;
        } else if (holding) {
            dev.wraith.combat.Input.restore(mc.options.sprintKey); // a real key-up, once; your own hold of the key stays
            holding = false;
        }
    }

    @Override
    protected void onDisable() {
        holding = false;
        dev.wraith.combat.Input.restore(MinecraftClient.getInstance().options.sprintKey);
    }

    @Override
    public void onWorldChange() { holding = false; }
}
