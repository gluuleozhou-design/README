package dev.wraith.module.impl.combat;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffects;

/**
 * When you hit an end crystal, removes it on your side straight away instead of waiting for the
 * server to confirm, so the spot is free for your next crystal one round-trip sooner. Purely
 * client-side: the packets you send are exactly the same as without it. Skipped when the hit
 * wouldn't break the crystal (Weakness with a weak item in hand).
 */
public final class CrystalOptimizer extends Module {
    public CrystalOptimizer() {
        super("Crystal Optimizer", "Broken crystals vanish instantly on your side", Category.COMBAT);
        icon(Icon.OPTIMIZE);
        sections(Section.CRYSTAL);
    }

    /** Called from a mixin right after an attack packet is sent. */
    public void onAttack(Entity target) {
        boolean bot = dev.wraith.WraithClient.get().modules().get(CrystalBot.class).isEnabled();
        if ((!isEnabled() && !bot) || !(target instanceof EndCrystalEntity crystal)) return; // Crystal Bot always gets it
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return;
        if (p.hasStatusEffect(StatusEffects.WEAKNESS) && !p.hasStatusEffect(StatusEffects.STRENGTH)
                && p.getAttributeValue(EntityAttributes.ATTACK_DAMAGE) <= 4.0) return; // this hit may not break it
        mc.world.removeEntity(crystal.getId(), Entity.RemovalReason.KILLED);
    }
}
