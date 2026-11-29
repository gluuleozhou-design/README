package dev.wraith.mixin;

import dev.wraith.module.impl.render.Freelook;
import net.minecraft.block.AbstractBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractBlock.AbstractBlockState.class)
public abstract class AbstractBlockStateMixin {
    /** Freelook's X-ray: no dark corners from the (hidden) rock around what's shown. */
    @Inject(method = "getAmbientOcclusionLightLevel", at = @At("HEAD"), cancellable = true)
    private void wraith$xrayShade(BlockView world, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        if (Freelook.xrayOn()) cir.setReturnValue(1f);
    }
}
