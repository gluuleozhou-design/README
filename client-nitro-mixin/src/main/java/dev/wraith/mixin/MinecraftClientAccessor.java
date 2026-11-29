package dev.wraith.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reads vanilla's own attack cooldown (the "miss" timer). While it's above zero vanilla throws
 * attack presses away: after a missed swing (10 ticks) and for the tick after a screen closes.
 */
@Mixin(MinecraftClient.class)
public interface MinecraftClientAccessor {
    @Accessor("attackCooldown")
    int wraith$getAttackCooldown();
}
