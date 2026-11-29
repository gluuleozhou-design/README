package dev.wraith.module.impl.render;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.WorldBoxes;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ColorSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

/** Replaces the thin black block outline with a coloured one. Rendering only. */
public final class BlockHighlight extends Module {
    public final ColorSetting color = add(new ColorSetting("Colour", "Outline colour", 0xFF8FD3FF));

    public final BooleanSetting themed = nitro(new BooleanSetting("Theme colour", "Use your theme's accent instead of the colour above", false));
    public final NumberSetting fill = nitro(new NumberSetting("Fill", "A see-through fill on the block (0 = outline only)", 12, 0, 50, 2).suffix("%"));
    public final BooleanSetting pulse = nitro(new BooleanSetting("Pulse", "The fill breathes gently", true));

    public BlockHighlight() {
        super("Block Highlight", "Coloured outline on the block you're looking at", Category.RENDER);
        icon(Icon.CUBE);
    }

    /** Called from the outline event: false hides vanilla's outline while this is on. */
    public boolean allowVanillaOutline() { return !isEnabled(); }

    public void collect() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled() || mc.world == null || !(mc.crosshairTarget instanceof BlockHitResult bhr) || mc.crosshairTarget.getType() != HitResult.Type.BLOCK) return;
        BlockPos b = bhr.getBlockPos();
        var shape = mc.world.getBlockState(b).getOutlineShape(mc.world, b);
        if (shape.isEmpty()) return;
        var box = shape.getBoundingBox();
        double g = 0.002;
        int c = themed.get() ? dev.wraith.theme.Ui.theme().accent | 0xFF000000 : color.get();
        float f = fill.getFloat() / 100f;
        if (pulse.get()) f *= 0.7f + 0.3f * (float) Math.sin(System.currentTimeMillis() / 300.0);
        WorldBoxes.add(b.getX() + box.minX - g, b.getY() + box.minY - g, b.getZ() + box.minZ - g,
                b.getX() + box.maxX + g, b.getY() + box.maxY + g, b.getZ() + box.maxZ + g, c, f);
    }
}
