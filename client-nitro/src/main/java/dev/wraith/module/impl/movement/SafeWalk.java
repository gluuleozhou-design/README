package dev.wraith.module.impl.movement;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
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
    public final NumberSetting minDrop = nitro(new NumberSetting("Min drop",
            "Only edges with at least this far to fall (1 = every edge; 2 lets you step down single blocks)", 2, 1, 6, 1).suffix(" blocks"));
    public final BooleanSetting readKeys = nitro(new BooleanSetting("Read your keys",
            "Also look the way your keys push you, so it catches you from a standstill before you've picked up speed", true));
    public final BooleanSetting blocksOnly = nitro(new BooleanSetting("Only holding blocks", "Only while you hold blocks (bridging)", false));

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
        boolean blocks = p.getMainHandStack().getItem() instanceof net.minecraft.item.BlockItem
                || p.getOffHandStack().getItem() instanceof net.minecraft.item.BlockItem;
        if (p.isOnGround() && (!blocksOnly.get() || blocks)) {
            Vec3d v = p.getVelocity();
            double len = Math.sqrt(v.x * v.x + v.z * v.z);
            if (len > 1e-4) edge = edgeAhead(mc, p, v.x / len, v.z / len, lookAhead.get() + len * 2);
            if (!edge && readKeys.get()) {
                double[] d = keyDirection(mc, p); // where your keys push you, before the speed builds up
                if (d != null) edge = edgeAhead(mc, p, d[0], d[1], lookAhead.get() + Math.max(len, 0.1) * 2);
            }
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

    /** Nothing to stand on {@code ahead} blocks along (dx, dz) for at least Min drop blocks down. */
    private boolean edgeAhead(MinecraftClient mc, ClientPlayerEntity p, double dx, double dz, double ahead) {
        Box bb = p.getBoundingBox().offset(dx * ahead, 0, dz * ahead);
        double y = bb.minY;
        int drop = minDrop.getInt();
        for (int j = 0; j < drop; j++) {
            // one block-tall slice under your feet, j blocks further down
            Box slice = new Box(bb.minX + 0.02, y - j - 1 + 0.01, bb.minZ + 0.02, bb.maxX - 0.02, y - j - 0.01, bb.maxZ - 0.02);
            if (!mc.world.isSpaceEmpty(p, slice, false)) return false; // ground within the drop: a step, not a fall
        }
        return true;
    }

    /** The unit direction your movement keys push you in, or null when none is held. */
    private static double[] keyDirection(MinecraftClient mc, ClientPlayerEntity p) {
        var o = mc.options;
        double fw = (dev.wraith.combat.Keys.held(o.forwardKey) ? 1 : 0) - (dev.wraith.combat.Keys.held(o.backKey) ? 1 : 0);
        double st = (dev.wraith.combat.Keys.held(o.leftKey) ? 1 : 0) - (dev.wraith.combat.Keys.held(o.rightKey) ? 1 : 0);
        if (fw == 0 && st == 0) return null;
        double yr = Math.toRadians(p.getYaw()), sin = Math.sin(yr), cos = Math.cos(yr);
        double x = st * cos - fw * sin, z = fw * cos + st * sin, l = Math.sqrt(x * x + z * z);
        return new double[]{x / l, z / l};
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
