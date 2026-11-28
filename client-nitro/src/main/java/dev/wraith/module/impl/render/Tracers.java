package dev.wraith.module.impl.render;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.WorldBoxes;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ColorSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Lines from your crosshair to nearby players (and optionally monsters). Rendering only. */
public final class Tracers extends Module {
    public final BooleanSetting players = add(new BooleanSetting("Players", "Lines to players", true));
    public final BooleanSetting hostiles = add(new BooleanSetting("Hostile mobs", "Lines to monsters", false));
    public final ColorSetting color = add(new ColorSetting("Colour", "Line colour", 0xB38FD3FF));
    public final BooleanSetting distanceColor = add(new BooleanSetting("Colour by distance", "Closer targets glow warmer", true));
    public final NumberSetting range = add(new NumberSetting("Range", "Farthest entity that gets a line (the server only sends players within its tracking range)", 128, 16, 1024, 16).suffix(" blocks"));

    public final BooleanSetting crystals = nitro(new BooleanSetting("Crystals", "Lines to end crystals close enough to hurt you (12 blocks)", false));
    public final BooleanSetting fade = nitro(new BooleanSetting("Fade with distance", "Far lines fade out so the near ones stand out", true));
    public final BooleanSetting markTarget = nitro(new BooleanSetting("Mark your target", "The line to whoever your combat modules are fighting is drawn in your theme's accent", true));

    public Tracers() {
        super("Tracers", "Draws lines to nearby players", Category.RENDER);
        icon(Icon.TRACERS);
    }

    public void collect(Camera cam, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled() || mc.world == null || mc.player == null) return;
        Vec3d eye = cam.getPos();
        Vec3d start = eye.add(Vec3d.fromPolar(cam.getPitch(), cam.getYaw()).multiply(0.6));
        double r2 = range.get() * range.get();
        for (Entity e : mc.world.getEntities()) {
            if (e == mc.player) continue;
            boolean crystal = crystals.get() && e instanceof net.minecraft.entity.decoration.EndCrystalEntity;
            boolean want = (players.get() && e instanceof PlayerEntity) || (hostiles.get() && e instanceof Monster) || crystal;
            if (!want) continue;
            Vec3d pos = e.getLerpedPos(tickDelta);
            double d2 = pos.squaredDistanceTo(eye);
            if (d2 > (crystal ? 144 : r2)) continue;
            int c = color.get();
            if (distanceColor.get()) {
                float f = MathHelper.clamp((float) Math.sqrt(d2) / 32f, 0f, 1f);
                c = ColorUtil.lerp(0xFFFF6B6B, c, f);
            }
            if (crystal) c = 0xFFD58CFF;
            boolean marked = markTarget.get() && e instanceof PlayerEntity pl && isTarget(pl);
            if (marked) c = dev.wraith.theme.Ui.theme().accent | 0xFF000000;
            if (fade.get() && !marked) {
                float k = 1f - 0.75f * MathHelper.clamp((float) (Math.sqrt(d2) / range.get()), 0f, 1f);
                c = ColorUtil.withAlpha(c, k * ((c >>> 24) / 255f));
            }
            double mid = e.getHeight() * 0.6;
            WorldBoxes.line(start.x, start.y, start.z, pos.x, pos.y + mid, pos.z, c);
        }
    }

    private static boolean isTarget(PlayerEntity p) {
        var m = dev.wraith.WraithClient.get().modules();
        var bot = m.get(dev.wraith.module.impl.combat.CrystalBot.class);
        if (bot.isEnabled() && bot.isTarget(p)) return true;
        var sb = m.get(dev.wraith.module.impl.combat.SwordBot.class);
        if (sb.isEnabled() && sb.currentTarget() == p) return true;
        var ka = m.get(dev.wraith.module.impl.combat.KillAura.class);
        return ka.isEnabled() && ka.currentTarget() == p;
    }
}
