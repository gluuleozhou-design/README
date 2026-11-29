package dev.wraith.mixin;

import dev.wraith.module.impl.render.Freelook;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    /** Freelook: no first-person hand floating in front of the free camera. */
    @Inject(method = "renderHand", at = @At("HEAD"), cancellable = true)
    private void wraith$noHand(CallbackInfo ci) {
        if (Freelook.cameraActive()) ci.cancel();
    }

}
