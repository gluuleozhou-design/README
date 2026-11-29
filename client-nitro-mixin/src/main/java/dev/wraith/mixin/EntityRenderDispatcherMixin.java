package dev.wraith.mixin;

import dev.wraith.module.impl.render.Freelook;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    /** Freelook's X-ray: mobs and items go; you, players, item frames, armor stands and storage carts stay. */
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void wraith$xrayEntities(Entity entity, Frustum frustum, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (Freelook.hidesEntity(entity)) cir.setReturnValue(false);
    }
}
