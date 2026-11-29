package dev.wraith.mixin;

import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void wraith$beginRotation(CallbackInfo ci) {
        dev.wraith.util.Compat.moveHook++;
        dev.wraith.combat.Combat.beforeMovementPacket((ClientPlayerEntity) (Object) this);
    }

    @Inject(method = "sendMovementPackets", at = @At("RETURN"))
    private void wraith$endRotation(CallbackInfo ci) {
        dev.wraith.combat.InvUtil.newTick(); // a new click window starts after each movement packet
        dev.wraith.combat.Combat.newWindow();
    }
}
