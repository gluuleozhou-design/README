package dev.wraith.mixin;

import dev.wraith.module.impl.render.Freelook;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow private boolean thirdPerson;

    @Shadow protected abstract void setPos(double x, double y, double z);

    @Shadow protected abstract void setRotation(float yaw, float pitch);

    /** Freelook (flying, or a Base Finder capture): the picture is drawn from the free camera, and your player (left where it stands) is drawn too. */
    @Inject(method = "update", at = @At("TAIL"))
    private void wraith$freelook(BlockView area, Entity focusedEntity, boolean thirdPersonView, boolean inverseView, float tickDelta, CallbackInfo ci) {
        if (!Freelook.cameraActive()) return;
        Vec3d p = Freelook.cameraPos(tickDelta);
        setRotation(Freelook.cameraYaw(), Freelook.cameraPitch());
        setPos(p.x, p.y, p.z);
        thirdPerson = true;
    }
}
