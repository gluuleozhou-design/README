package dev.wraith.mixin;

import net.minecraft.client.font.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes a baked glyph's vertical bounds so Wraith can measure font metrics at runtime. */
@Mixin(BakedGlyph.class)
public interface BakedGlyphAccessor {
    @Accessor("minY")
    float wraith$getMinY();

    @Accessor("maxY")
    float wraith$getMaxY();
}
