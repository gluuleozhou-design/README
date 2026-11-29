package dev.wraith.mixin;

import dev.wraith.module.impl.render.Freelook;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.PlayerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {
    /** Freelook: your movement keys fly the camera, so your player stands still (nothing held, nothing sent). */
    @Inject(method = "tick", at = @At("TAIL"))
    private void wraith$freelookStill(CallbackInfo ci) {
        if (!Freelook.active()) return;
        InputAccessor a = (InputAccessor) (Object) this;
        a.wraith$setMovementForward(0f);
        a.wraith$setMovementSideways(0f);
        a.wraith$setPlayerInput(PlayerInput.DEFAULT);
    }
}
