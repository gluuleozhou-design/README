package dev.wraith.module.impl.movement;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Creative-style flight. Anti-kick dips you slightly every so often so vanilla servers don't
 * kick you for floating. Note: anticheats will flag flight on servers that don't allow it.
 */
public final class Flight extends Module {
    public final NumberSetting speed = add(new NumberSetting("Speed", "Horizontal flight speed (1 = creative)", 1.0, 0.2, 5.0, 0.1).suffix("x"));
    public final BooleanSetting antiKick = add(new BooleanSetting("Anti-kick", "Dip down a little every couple of seconds", true));
    public final NumberSetting kickInterval = add(new NumberSetting("Dip every", "Ticks between anti-kick dips", 40, 10, 80, 5).suffix(" ticks")
            .visibleWhen(antiKick::get));
    public final BooleanSetting brake = nitro(new BooleanSetting("Brake", "Stop drifting the moment you let go of your movement keys", true));
    public final BooleanSetting safeLanding = nitro(new BooleanSetting("Safe landing",
            "Turned off high up, it flies you down to just above the ground first instead of dropping you (turn it on again to keep flying)", true));

    private int ticks, landTicks;
    private boolean landing;

    public Flight() {
        super("Flight", "Fly like in creative", Category.MOVEMENT);
        icon(Icon.WINGS);
        inline(speed);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null) return;
        PlayerAbilities a = p.getAbilities();
        a.flying = true;
        if (landing) {
            land(p, a);
            return;
        }
        a.setFlySpeed(0.05f * speed.getFloat());
        if (brake.get() && !moving(mc)) {
            Vec3d v = p.getVelocity();
            p.setVelocity(v.x * 0.35, v.y, v.z * 0.35);
        }
        if (antiKick.get() && ++ticks % kickInterval.getInt() == 0 && !p.isOnGround()) {
            Vec3d v = p.getVelocity();
            p.setVelocity(v.x, -0.04, v.z);
        }
    }

    /** Down at a steady rate (faster the higher you are) until a short hop from the ground, then off. */
    private void land(ClientPlayerEntity p, PlayerAbilities a) {
        a.setFlySpeed(0.05f);
        double drop = dropBelow(p);
        if (drop < 0 || drop <= 1 || p.isOnGround() || p.isTouchingWater() || p.isInLava() || ++landTicks > 600) {
            landing = false;
            super.setEnabled(false, true);
            return;
        }
        Vec3d v = p.getVelocity();
        p.setVelocity(v.x * 0.8, -Math.min(0.9, 0.2 + drop * 0.06), v.z * 0.8);
    }

    private static boolean moving(MinecraftClient mc) {
        var o = mc.options;
        return dev.wraith.combat.Keys.held(o.forwardKey) || dev.wraith.combat.Keys.held(o.backKey)
                || dev.wraith.combat.Keys.held(o.leftKey) || dev.wraith.combat.Keys.held(o.rightKey);
    }

    /** Whole blocks of air under your feet (up to 64), or -1 when there's nothing to land on in range. */
    private static double dropBelow(ClientPlayerEntity p) {
        Box bb = p.getBoundingBox();
        for (int j = 0; j < 64; j++) {
            Box slice = new Box(bb.minX + 0.01, bb.minY - j - 1, bb.minZ + 0.01, bb.maxX - 0.01, bb.minY - j - 0.001, bb.maxZ - 0.01);
            if (!p.getWorld().isSpaceEmpty(p, slice, false)) return j;
        }
        return -1;
    }

    /** Your off switch: high up (a fall that would hurt) it lands you first; on again mid-landing keeps flying. */
    @Override
    public void setEnabled(boolean value, boolean notify) {
        if (value && landing) {
            landing = false; // still on: back to flying
            return;
        }
        if (!value && notify && isEnabled() && !landing && safeLanding.get()) {
            ClientPlayerEntity p = MinecraftClient.getInstance().player;
            if (p != null && !p.isOnGround() && !p.getAbilities().creativeMode && !p.isSpectator() && dropBelow(p) >= 4) {
                landing = true;
                landTicks = 0;
                dev.wraith.WraithClient.get().notifications().info("Flight", "Bringing you down safely");
                return;
            }
        }
        if (!value) landing = false;
        super.setEnabled(value, notify);
    }

    @Override
    public String getSuffix() { return landing ? "Landing" : null; }

    @Override
    public void onWorldChange() {
        if (landing) {
            landing = false;
            super.setEnabled(false, false);
        }
    }

    @Override
    protected void onDisable() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        PlayerAbilities a = p.getAbilities();
        a.setFlySpeed(0.05f);
        if (!a.creativeMode && !p.isSpectator()) a.flying = false;
    }
}
