package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.AttackAnalysis;

/**
 * Hitting an entity the crosshair is not on.
 *
 * <p><b>Detects:</b> attacks whose line of sight misses the target's hitbox. A vanilla client can only attack what
 * is under its crosshair, so this exposes auras that do not turn the player, or turn too little.
 *
 * <p><b>Looks similar but is legitimate:</b> fast targets seen late, flicking onto a target within one tick.
 *
 * <p><b>Handled by:</b> testing every position the target may have been displayed at with a margin around the
 * hitbox, and using the rotation of the same client tick, which is the one the client aimed with.
 */
public final class OffTargetCheck extends SimpleCheck {

    public OffTargetCheck() {
        super(new CheckInfo("killaura-off-target", "KillAura", "(Off-Target)", CheckCategory.COMBAT,
            "Attacking entities the crosshair is not pointing at"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        if (!context.tick().exact()) {
            return;
        }
        for (AttackAnalysis attack : context.attacks()) {
            // Inside the hitbox every direction hits.
            if (!attack.aimedAt() && attack.distance() > 0.0) {
                fail(context, state, 1.0,
                    () -> format("Attacked %s while the crosshair pointed past its hitbox; vanilla can only attack what it aims at.",
                        attack.target().getName()),
                    () -> format("yaw %.1f, pitch %.1f | target %.2f blocks away, rewound %d ticks", context.tracker().yaw(),
                        context.tracker().pitch(), attack.distance(), attack.rewindTicks()));
            }
        }
    }
}
