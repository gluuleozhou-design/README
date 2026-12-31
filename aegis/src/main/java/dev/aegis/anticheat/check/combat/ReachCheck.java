package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.AttackAnalysis;

/**
 * Hitting an entity from too far away.
 *
 * <p><b>Detects:</b> an attack whose target's hitbox was outside the attacker's entity interaction range (3
 * blocks in survival) at every moment the attacker could have been seeing.
 *
 * <p><b>Looks similar but is legitimate:</b> targets running away, which the attacker still sees closer because
 * of ping; creative mode and range attributes; sneaking, which moves the eyes.
 *
 * <p><b>Handled by:</b> rewinding the target to what the attacker had received, taking the closest of all
 * positions the client may have displayed, and reading the range attribute.
 */
public final class ReachCheck extends SimpleCheck {

    private double tolerance;

    public ReachCheck() {
        super(new CheckInfo("reach", "Reach", null, CheckCategory.COMBAT, "Attacking entities beyond the interaction range"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        for (AttackAnalysis attack : context.attacks()) {
            if (attack.distance() > attack.range() + tolerance) {
                fail(context, state, 1.0,
                    () -> format("Attacked %s from %.2f blocks away, outside the permitted interaction range of %.2f blocks.",
                        attack.target().getName(), attack.distance(), attack.range()),
                    () -> format("closest of all positions the attacker could have seen | target rewound %d ticks",
                        attack.rewindTicks()));
            }
        }
    }
}
