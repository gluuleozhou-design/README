package dev.wraith.mixin;

import net.minecraft.client.option.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyBinding.class)
public abstract class KeyBindingMixin {
    /** Vanilla calls this whenever a keybind changes (Controls screen, options loaded): re-read them. */
    @Inject(method = "updateKeysByCode", at = @At("TAIL"))
    private static void wraith$keysChanged(CallbackInfo ci) {
        dev.wraith.combat.Keys.markChanged();
    }
}
