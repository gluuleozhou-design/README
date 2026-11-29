package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.render.ESP;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void wraith$onFrame(boolean tick, CallbackInfo ci) {
        WraithClient wraith = WraithClient.get();
        if (wraith != null) {
            dev.wraith.util.Compat.frameHook++;
            wraith.onFrame();
        }
    }

    /** ESP outlines. */
    @Inject(method = "hasOutline", at = @At("RETURN"), cancellable = true)
    private void wraith$outline(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        WraithClient wraith = WraithClient.get();
        if (wraith == null || wraith.modules() == null || cir.getReturnValueZ()) return;
        if (wraith.modules().get(ESP.class).wantsOutline(entity)) cir.setReturnValue(true);
    }
}
