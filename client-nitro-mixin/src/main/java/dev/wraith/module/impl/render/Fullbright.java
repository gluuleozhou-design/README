package dev.wraith.module.impl.render;

import dev.wraith.mixin.SimpleOptionAccessor;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;

/** Lights up caves and the night by raising gamma past the slider's limit. Rendering only. */
public final class Fullbright extends Module {
    public final NumberSetting brightness = add(new NumberSetting("Brightness", "Strength of the effect", 100, 10, 100, 5).suffix("%"));

    public final BooleanSetting adaptive = nitro(new BooleanSetting("Adaptive",
            "Only as bright as the dark around you calls for: full in caves and at night, none in daylight, so colours stay true where you can already see", false));
    public final BooleanSetting smooth = nitro(new BooleanSetting("Smooth", "Ease the brightness in (and between levels when Adaptive is on) instead of snapping", true));

    private Double saved;
    private double level = -1;

    public Fullbright() {
        super("Fullbright", "Lights up caves and the night", Category.RENDER);
        icon(Icon.SUN);
        inline(brightness);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        var gamma = mc.options.getGamma();
        if (saved == null) saved = gamma.getValue() > 1.0 ? 0.5 : gamma.getValue();
        double want = 1.0 + 15.0 * brightness.get() / 100.0;
        if (adaptive.get() && mc.world != null && mc.player != null) {
            var pos = net.minecraft.util.math.BlockPos.ofFloored(mc.player.getEyePos());
            int block = mc.world.getLightLevel(net.minecraft.world.LightType.BLOCK, pos);
            int sky = mc.world.getLightLevel(net.minecraft.world.LightType.SKY, pos) - mc.world.getAmbientDarkness();
            double dark = 1.0 - Math.max(block, Math.max(0, sky)) / 15.0;
            want = saved + (want - saved) * dark;
        }
        if (level < 0) level = saved;
        level = smooth.get() ? level + (want - level) * 0.25 : want; // about a third of a second to settle
        ((SimpleOptionAccessor) (Object) gamma).wraith$setRawValue(level);
    }

    /** Puts your own brightness back (also called before the game saves its options on exit). */
    public void restore() {
        if (saved == null) return;
        ((SimpleOptionAccessor) (Object) MinecraftClient.getInstance().options.getGamma()).wraith$setRawValue(saved);
        saved = null;
        level = -1;
    }

    @Override
    protected void onDisable() { restore(); }
}
