package dev.wraith.module.impl.movement;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerAbilities;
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

    private int ticks;

    public Flight() {
        super("Flight", "Fly like in creative", Category.MOVEMENT);
        icon(Icon.WINGS);
        inline(speed);
    }

    @Override
    protected void onPreTick() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        PlayerAbilities a = p.getAbilities();
        a.flying = true;
        a.setFlySpeed(0.05f * speed.getFloat());
        if (antiKick.get() && ++ticks % kickInterval.getInt() == 0 && !p.isOnGround()) {
            Vec3d v = p.getVelocity();
            p.setVelocity(v.x, -0.04, v.z);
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
