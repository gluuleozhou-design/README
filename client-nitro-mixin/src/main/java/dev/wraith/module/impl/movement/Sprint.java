package dev.wraith.module.impl.movement;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import net.minecraft.client.MinecraftClient;

/**
 * Holds your sprint key for you (a real key-down event, like your finger), exactly like vanilla's
 * "Toggle sprint" option: you sprint whenever you could sprint by hand, and never when you couldn't.
 */
public final class Sprint extends Module {
    public Sprint() {
        super("Sprint", "Always sprints when you could (like toggle sprint)", Category.MOVEMENT);
        icon(Icon.DOUBLE_CHEVRON);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.currentScreen != null || dev.wraith.combat.Combat.sprintResetActive()) return;
        dev.wraith.combat.Input.hold(mc.options.sprintKey, true); // nothing sent if it's already held (or toggled on)
    }

    @Override
    protected void onDisable() {
        dev.wraith.combat.Input.restore(MinecraftClient.getInstance().options.sprintKey);
    }
}
