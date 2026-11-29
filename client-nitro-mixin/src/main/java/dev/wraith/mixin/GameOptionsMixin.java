package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.render.Fullbright;
import net.minecraft.client.option.GameOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameOptions.class)
public abstract class GameOptionsMixin {
    /** Never write Fullbright's boosted gamma to options.txt (it re-applies next tick). */
    @Inject(method = "write", at = @At("HEAD"))
    private void wraith$beforeWrite(CallbackInfo ci) {
        WraithClient w = WraithClient.get();
        if (w != null && w.modules() != null) w.modules().get(Fullbright.class).restore();
        dev.wraith.module.impl.render.Freelook.abortCapture(); // a capture's brightness too
    }

    /**
     * Remember chunks: draw out to your own render distance, not just the server's view distance,
     * so remembered chunks past it show too.
     */
    @Inject(method = "getClampedViewDistance", at = @At("RETURN"), cancellable = true)
    private void wraith$drawRemembered(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
        if (!dev.wraith.module.impl.render.Freelook.remembersChunks()) return;
        int own = (Integer) ((GameOptions) (Object) this).getViewDistance().getValue();
        if (own > cir.getReturnValueI()) cir.setReturnValue(own);
    }

    /** Options saved (that's when changed keybinds are stored): re-read your keybinds. */
    @Inject(method = "write", at = @At("TAIL"))
    private void wraith$afterWrite(CallbackInfo ci) {
        dev.wraith.combat.Keys.markChanged();
    }
}
