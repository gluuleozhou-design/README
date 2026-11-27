package dev.wraith.module.impl.render;

import dev.wraith.hook.Accessors;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;

/** Lights up caves and the night by raising gamma past the slider's limit. Rendering only. */
public final class Fullbright extends Module {
    public final NumberSetting brightness = add(new NumberSetting("Brightness", "Strength of the effect", 100, 10, 100, 5).suffix("%"));

    private Double saved;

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
        Accessors.setOptionValue(gamma, 1.0 + 15.0 * brightness.get() / 100.0);
    }

    /** Puts your own brightness back (also called before the game saves its options on exit). */
    public void restore() {
        if (saved == null) return;
        Accessors.setOptionValue(MinecraftClient.getInstance().options.getGamma(), saved);
        saved = null;
    }

    @Override
    protected void onDisable() { restore(); }
}
