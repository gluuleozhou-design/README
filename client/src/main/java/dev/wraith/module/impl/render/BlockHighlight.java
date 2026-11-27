package dev.wraith.module.impl.render;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.WorldBoxes;
import dev.wraith.setting.ColorSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

/** Replaces the thin black block outline with a coloured one. Rendering only. */
public final class BlockHighlight extends Module {
    public final ColorSetting color = add(new ColorSetting("Colour", "Outline colour", 0xFF8FD3FF));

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
        WorldBoxes.add(b.getX() + box.minX - g, b.getY() + box.minY - g, b.getZ() + box.minZ - g,
                b.getX() + box.maxX + g, b.getY() + box.maxY + g, b.getZ() + box.maxZ + g, color.get());
    }
}
