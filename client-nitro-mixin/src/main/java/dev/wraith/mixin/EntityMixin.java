package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.render.ESP;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityMixin {
    /** Freelook: mouse movement turns the free camera, not your player. */
    @Inject(method = "changeLookDirection", at = @At("HEAD"), cancellable = true)
    private void wraith$freelookLook(double cursorDeltaX, double cursorDeltaY, CallbackInfo ci) {
        if (dev.wraith.module.impl.render.Freelook.look((Entity) (Object) this, cursorDeltaX, cursorDeltaY)) ci.cancel();
    }

    /** ESP: highlighted entities keep drawing past vanilla's entity render distance. */
    @Inject(method = "shouldRender(D)Z", at = @At("HEAD"), cancellable = true)
    private void wraith$espFar(double distance, CallbackInfoReturnable<Boolean> cir) {
        WraithClient w = WraithClient.get();
        if (w == null || w.modules() == null) return;
        if (w.modules().get(ESP.class).forceRender((Entity) (Object) this, distance)) cir.setReturnValue(true);
    }

    /** ESP outline colour. */
    @Inject(method = "getTeamColorValue", at = @At("HEAD"), cancellable = true)
    private void wraith$espColor(CallbackInfoReturnable<Integer> cir) {
        WraithClient w = WraithClient.get();
        if (w == null || w.modules() == null) return;
        Integer c = w.modules().get(ESP.class).outlineColor((Entity) (Object) this);
        if (c != null) cir.setReturnValue(c);
    }
}
