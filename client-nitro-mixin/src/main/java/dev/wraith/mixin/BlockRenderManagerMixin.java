package dev.wraith.mixin;

import dev.wraith.module.impl.render.Freelook;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Freelook's X-ray, while chunks are built: hidden blocks aren't drawn, the ones kept are drawn on every side. */
@Mixin(BlockRenderManager.class)
public abstract class BlockRenderManagerMixin {
    @Inject(method = "renderBlock", at = @At("HEAD"), cancellable = true)
    private void wraith$xrayHide(BlockState state, BlockPos pos, BlockRenderView world, MatrixStack matrices,
                                 VertexConsumer vertexConsumer, boolean cull, Random random, CallbackInfo ci) {
        if (Freelook.hides(state)) ci.cancel();
    }

    @ModifyVariable(method = "renderBlock", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private boolean wraith$xrayAllSides(boolean cull) {
        return !Freelook.xrayOn() && cull;
    }

    @Inject(method = "renderFluid", at = @At("HEAD"), cancellable = true)
    private void wraith$xrayFluids(CallbackInfo ci) {
        if (Freelook.xrayOn()) ci.cancel();
    }
}
