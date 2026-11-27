package dev.wraith.module.impl.render;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.WorldBoxes;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ColorSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Highlights entities through walls, either with Minecraft's own glowing outline (recoloured)
 * or with line boxes. Rendering only: nothing is sent to the server.
 */
public final class ESP extends Module {
    public final ModeSetting style = add(new ModeSetting("Style", "Glow outline or line boxes", "Outline", "Outline", "Box"));
    public final NumberSetting range = add(new NumberSetting("Range", "Highlight anything this close that the server sends you (it only sends players within its tracking range, often 48-128 blocks)", 512, 16, 1024, 16).suffix(" blocks"));
    public final BooleanSetting farOutline = add(new BooleanSetting("Past render distance", "Outline style: keep drawing highlighted entities past vanilla's ~64-block entity cutoff, out to your Range", true)
            .visibleWhen(() -> style.is("Outline")));
    public final BooleanSetting players = add(new BooleanSetting("Players", "Highlight players", true));
    public final ModeSetting playerColors = add(new ModeSetting("Player colours", "Fixed colour, team colour, or by health", "Health", "Static", "Team", "Health")
            .visibleWhen(players::get));
    public final ColorSetting playerColor = add(new ColorSetting("Player colour", "Colour used for players", 0xFF8FD3FF)
            .visibleWhen(() -> players.get() && playerColors.is("Static")));
    public final BooleanSetting hostiles = add(new BooleanSetting("Hostile mobs", "Highlight monsters", false));
    public final ColorSetting hostileColor = add(new ColorSetting("Hostile colour", "Colour used for monsters", 0xFFFF7A8A).visibleWhen(hostiles::get));
    public final BooleanSetting passives = add(new BooleanSetting("Passive mobs", "Highlight animals and villagers", false));
    public final ColorSetting passiveColor = add(new ColorSetting("Passive colour", "Colour used for passive mobs", 0xFF8CF5B0).visibleWhen(passives::get));
    public final BooleanSetting crystals = add(new BooleanSetting("Crystals", "Highlight end crystals", true));
    public final ColorSetting crystalColor = add(new ColorSetting("Crystal colour", "Colour used for crystals", 0xFFD58CFF).visibleWhen(crystals::get));
    public final BooleanSetting items = add(new BooleanSetting("Items", "Highlight dropped items", false));
    public final ColorSetting itemColor = add(new ColorSetting("Item colour", "Colour used for items", 0xFFFFE08A).visibleWhen(items::get));

    public ESP() {
        super("ESP", "Highlights entities through walls", Category.RENDER);
        icon(Icon.EYE);
    }

    /** Colour for {@code e}, or null if ESP doesn't cover it. */
    public Integer colorFor(Entity e) {
        if (!isEnabled() || e == MinecraftClient.getInstance().player) return null;
        if (e instanceof PlayerEntity pl) {
            if (!players.get()) return null;
            return switch (playerColors.get()) {
                case "Team" -> null; // keep vanilla's team colour
                case "Health" -> {
                    float f = MathHelper.clamp((pl.getHealth() + pl.getAbsorptionAmount()) / pl.getMaxHealth(), 0f, 1f);
                    int r = (int) (255 * Math.min(1f, 2f * (1f - f))), g = (int) (255 * Math.min(1f, 2f * f));
                    yield 0xFF000000 | (r << 16) | (g << 8) | 70;
                }
                default -> playerColor.get();
            };
        }
        if (e instanceof EndCrystalEntity) return crystals.get() ? crystalColor.get() : null;
        if (e instanceof ItemEntity) return items.get() ? itemColor.get() : null;
        if (e instanceof Monster) return hostiles.get() ? hostileColor.get() : null;
        if (e instanceof PassiveEntity) return passives.get() ? passiveColor.get() : null;
        return null;
    }

    private boolean covers(Entity e) {
        if (!isEnabled() || e == MinecraftClient.getInstance().player) return false;
        if (e instanceof PlayerEntity) return players.get();
        if (e instanceof EndCrystalEntity) return crystals.get();
        if (e instanceof ItemEntity) return items.get();
        if (e instanceof Monster) return hostiles.get();
        if (e instanceof PassiveEntity) return passives.get();
        return false;
    }

    private boolean inRange(Entity e) {
        var p = MinecraftClient.getInstance().player;
        double r = range.get();
        return p != null && e.squaredDistanceTo(p) <= r * r;
    }

    /** Called from a mixin on {@code MinecraftClient.hasOutline}. */
    public boolean wantsOutline(Entity e) { return style.is("Outline") && covers(e) && inRange(e); }

    /**
     * Called from a mixin on {@code Entity.shouldRender(double)}: vanilla stops drawing entities
     * about 64 blocks out (times your Entity Distance), which also ends their outline. Highlighted
     * ones keep drawing out to Range.
     */
    public boolean forceRender(Entity e, double distSq) {
        if (!isEnabled() || !style.is("Outline") || !farOutline.get() || !covers(e)) return false;
        double r = range.get();
        return distSq <= r * r;
    }

    /** Called from a mixin on {@code Entity.getTeamColorValue}; null keeps vanilla's colour. */
    public Integer outlineColor(Entity e) {
        if (!style.is("Outline") || !covers(e)) return null;
        Integer c = colorFor(e);
        return c == null ? null : c & 0xFFFFFF;
    }

    public void collectBoxes(float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled() || !style.is("Box") || mc.world == null) return;
        for (Entity e : mc.world.getEntities()) {
            if (!covers(e) || !inRange(e)) continue;
            Integer c = colorFor(e);
            if (c == null) c = e.getTeamColorValue() | 0xFF000000;
            Vec3d lerped = e.getLerpedPos(tickDelta);
            Box b = e.getBoundingBox().offset(lerped.subtract(e.getPos()));
            WorldBoxes.add(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, c);
        }
    }

    @Override
    public String getSuffix() { return style.get(); }
}
