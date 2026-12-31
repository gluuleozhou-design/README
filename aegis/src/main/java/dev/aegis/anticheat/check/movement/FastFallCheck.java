package dev.aegis.anticheat.check.movement;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;

/**
 * Falling faster than gravity.
 *
 * <p><b>Detects:</b> downward movement beyond one tick of gravity on top of the previous fall speed.
 *
 * <p><b>Looks similar but is legitimate:</b> bumping the head mid-jump (upward speed is lost at once), downward
 * knockback, entering or leaving liquids, ladders and webs, the end of slow falling.
 *
 * <p><b>Handled by:</b> only judging players who were already falling, using the strongest gravity that could
 * apply, and skipping ticks with server-sent velocity.
 */
public final class FastFallCheck extends SimpleCheck {

    private double tolerance;

    public FastFallCheck() {
        super(new CheckInfo("fast-fall", "FastFall", null, CheckCategory.MOVEMENT, "Falling faster than gravity pulls"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || move.dy() >= 0.0 || move.previousDy() > 0.0) {
            return;
        }
        double excess = move.minFall() - move.dy() - tolerance;
        if (excess <= 0.0 || Exemptions.notFreeFalling(context.tracker())
            || context.tracker().recentlyAny(2, MovementContext.KNOCKBACK, MovementContext.EXPLOSION,
                MovementContext.TELEPORT, MovementContext.RESPAWN)) {
            return;
        }
        failUnlessBlocksChange(context, state, excess,
            () -> format("Fell %.3f blocks in one tick, but gravity could only have pulled the player down %.3f.",
                -move.dy(), -move.minFall()),
            () -> format("previous tick %+.3f", move.previousDy()));
    }
}
