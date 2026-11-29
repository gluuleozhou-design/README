package dev.wraith.mixin;

import net.minecraft.client.option.SimpleOption;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SimpleOption.class)
public interface SimpleOptionAccessor {
    /** Sets the raw value without the slider's range check (Fullbright's gamma). */
    @Accessor("value")
    void wraith$setRawValue(Object value);
}
