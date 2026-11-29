package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.combat.Reach;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerEntity.class)
public abstract class PlayerEntityMixin {
    @Inject(method = "getEntityInteractionRange", at = @At("RETURN"), cancellable = true)
    private void wraith$reach(CallbackInfoReturnable<Double> cir) {
        if ((Object) this != MinecraftClient.getInstance().player) return;
        WraithClient w = WraithClient.get();
        if (w == null) return;
        double r = w.modules().get(Reach.class).reachOverride();
        if (r > cir.getReturnValueD()) cir.setReturnValue(r);
    }

    @Inject(method = "getBlockInteractionRange", at = @At("RETURN"), cancellable = true)
    private void wraith$blockReach(CallbackInfoReturnable<Double> cir) {
        if ((Object) this != MinecraftClient.getInstance().player) return;
        WraithClient w = WraithClient.get();
        if (w == null || w.modules() == null) return;
        double r = w.modules().get(Reach.class).blockReachOverride();
        if (r > cir.getReturnValueD()) cir.setReturnValue(r);
    }
}
