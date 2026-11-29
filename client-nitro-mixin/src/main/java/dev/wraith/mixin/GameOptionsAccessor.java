package dev.wraith.mixin;

import net.minecraft.client.option.GameOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GameOptions.class)
public interface GameOptionsAccessor {
    /** The view distance the server told us it uses (0 if it hasn't). */
    @Accessor("serverViewDistance")
    int wraith$getServerViewDistance();
}
