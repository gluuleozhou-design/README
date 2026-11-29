package dev.wraith.mixin;

import dev.wraith.module.impl.render.Freelook;
import net.minecraft.client.world.ClientChunkManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientChunkManager.class)
public abstract class ClientChunkManagerMixin {
    /**
     * Remember chunks: vanilla only has room for chunks a little past the server's view distance;
     * make room out to your own render distance so chunks you've been near can stay.
     */
    @Inject(method = "getChunkMapRadius", at = @At("RETURN"), cancellable = true)
    private static void wraith$roomForMemory(int loadDistance, CallbackInfoReturnable<Integer> cir) {
        int want = Freelook.memoryRadius();
        if (want > cir.getReturnValueI()) cir.setReturnValue(want);
    }
}
