package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.combat.CrystalOptimizer;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerInteractionManager.class)
public abstract class ClientPlayerInteractionManagerMixin {
    /** Whether you were sprinting going into the hit (vanilla turns sprint off during a knockback hit). */
    @Inject(method = "attackEntity", at = @At("HEAD"))
    private void wraith$beforeAttack(PlayerEntity player, Entity target, CallbackInfo ci) {
        dev.wraith.combat.Combat.sprintingIntoHit = player.isSprinting();
        dev.wraith.combat.Combat.chargeIntoHit = player.getAttackCooldownProgress(0.5f);
    }

    /** Crystal Optimizer: after the attack packet has gone out. */
    @Inject(method = "attackEntity", at = @At("TAIL"))
    private void wraith$afterAttack(PlayerEntity player, Entity target, CallbackInfo ci) {
        WraithClient w = WraithClient.get();
        if (w != null && w.modules() != null) w.modules().get(CrystalOptimizer.class).onAttack(target);
        dev.wraith.combat.Combat.onAttacked(target);
    }
}
