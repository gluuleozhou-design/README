package dev.wraith.model;

import dev.wraith.combat.Duel;
import dev.wraith.combat.ExplosionDamage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Who each model fights first when there's a choice, as a nudge on every module's own target
 * score (in blocks of distance: lower is sooner). Nexus adds nothing.
 * <ul>
 *   <li><b>Sentinel</b> (Threat): whoever can hurt you right now: facing you, charged, close.</li>
 *   <li><b>Revenant</b> (Pops): whoever is burning totems: popped the most, empty hand.</li>
 *   <li><b>Oblivion</b> (Finisher): whoever is closest to dying.</li>
 * </ul>
 */
public final class Priority {
    private Priority() {}

    public static double bias(LivingEntity e) {
        if (!Sense.active() || !(e instanceof PlayerEntity pl)) return 0;
        var me = MinecraftClient.getInstance().player;
        if (me == null) return 0;
        float hp = ExplosionDamage.health(e);
        boolean totem = ExplosionDamage.holdsTotem(e);
        double stay = e == Sense.focus() ? -0.5 : 0; // a little loyalty: no flicking between two
        return stay + switch (Sense.doc().priority) {
            case "Threat" -> {
                double b = Duel.facingMe(e) ? -1.5 : 0;
                double close = e.distanceTo(me) < 4.5 ? 1.0 : 0.3;
                yield b - 2.0 * Duel.theirCharge(e) * close;
            }
            case "Pops" -> -1.2 * Math.min(5, Sense.mind().foe(pl.getUuid()).pops) - (totem ? 0 : 3) - (hp < 10 ? 1 : 0);
            case "Finisher" -> hp * 0.25 - (totem ? 0 : 4);
            default -> 0;
        };
    }
}
