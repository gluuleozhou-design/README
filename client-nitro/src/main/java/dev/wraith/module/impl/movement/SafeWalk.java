package dev.wraith.module.impl.movement;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Holds your sneak key for you right at block edges so you don't walk off, then lets go once
 * you're back on solid ground. It's your real sneak key: a key-down event when it starts and a
 * key-up when it stops, through Minecraft's own input handler, exactly what your finger would
 * send (key-sound mods hear it). With sneak set to Toggle, it presses once to start and once to
 * stop, like you would.
 */
public final class SafeWalk extends Module {
    public final NumberSetting lookAhead = add(new NumberSetting("Edge distance", "How close to the edge it starts sneaking", 0.25, 0.05, 0.6, 0.05).suffix(" blocks"));

    private boolean pressed;

    public SafeWalk() {
        super("Safe Walk", "Sneaks at edges so you don't fall off", Category.MOVEMENT);
        icon(Icon.EDGE);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || p.getAbilities().flying) {
            release(mc);
            return;
        }
        boolean edge = false;
        if (p.isOnGround()) {
            Vec3d v = p.getVelocity();
            double len = Math.sqrt(v.x * v.x + v.z * v.z);
            double ahead = lookAhead.get() + len * 2;
            double nx = len > 1e-4 ? v.x / len * ahead : 0, nz = len > 1e-4 ? v.z / len * ahead : 0;
            Box below = p.getBoundingBox().offset(nx, -0.6, nz).contract(0.02);
            edge = len > 1e-4 && mc.world.isSpaceEmpty(p, below, false);
        }
        if (edge) {
            if (!mc.options.sneakKey.isPressed()) {
                dev.wraith.combat.Input.hold(mc.options.sneakKey, true);
                pressed = true;
            }
        } else {
            release(mc);
        }
    }

    /** Let go of the sneak we pressed (a real key-up); your own hold of sneak stays. */
    private void release(MinecraftClient mc) {
        if (!pressed) return;
        pressed = false;
        dev.wraith.combat.Input.restore(mc.options.sneakKey);
    }

    @Override
    protected void onDisable() { release(MinecraftClient.getInstance()); }
}
