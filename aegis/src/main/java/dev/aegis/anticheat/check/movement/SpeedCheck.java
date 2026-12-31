package dev.aegis.anticheat.check.movement;

import static dev.aegis.anticheat.check.Text.format;
import static dev.aegis.anticheat.check.Text.perSecond;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;

/**
 * Moving further horizontally in a tick than physics allows.
 *
 * <p><b>Detects:</b> horizontal distance above the speed carried over from the previous tick plus the most the
 * player's input could add. There is no fixed speed limit: the allowance follows from the last tick, the
 * block underfoot, attributes, effects and server-sent velocity.
 *
 * <p><b>Looks similar but is legitimate:</b> ice, sprint jumping, knockback, explosions, speed effects, depth
 * strider, crowds of entities, being squeezed out of a block, pistons, elytra, riptide, vehicles, flight.
 *
 * <p><b>Handled by:</b> all of these either feed the allowance or suspend the check. Leftover speed after any
 * of them is legitimate by construction, because it is part of the next tick's allowance.
 */
public final class SpeedCheck extends SimpleCheck {

    /** Speed at which a client leaves a block it is stuck in. */
    private static final double SQUEEZE_SPEED = 0.1 * Math.sqrt(2.0);

    private double tolerance;

    public SpeedCheck() {
        super(new CheckInfo("speed", "Speed", null, CheckCategory.MOVEMENT,
            "Horizontal movement beyond what momentum, input and surroundings allow"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || move.idle() || move.horizontal() <= move.maxHorizontal() + tolerance
            || Exemptions.externalForces(context.tracker())) {
            return;
        }
        double allowed = move.maxHorizontal() + tolerance + move.entityPush();
        if (move.wallContact()) {
            allowed = Math.max(allowed, SQUEEZE_SPEED + move.acceleration() + tolerance);
        }
        double excess = move.horizontal() - allowed;
        if (excess <= 0.0) {
            return;
        }
        double limit = allowed;
        failUnlessBlocksChange(context, state, excess,
            () -> format("Moved %.3f blocks horizontally in one tick while %s, but momentum and input allowed at most %.3f.",
                move.horizontal(), describe(move, context), limit),
            () -> format("%.2f b/s, limit %.2f b/s | carried %.3f + input %.3f + jump %.2f + server velocity %.3f",
                perSecond(move.horizontal()), perSecond(limit), move.carriedSpeed(), move.acceleration(),
                move.jumpBoost(), move.impulseSpeed()));
    }

    private static String describe(MovementSample move, TickContext context) {
        String state = move.sprinting() ? "sprinting" : "walking";
        if (context.tracker().recently(MovementContext.FLUID, 2)) {
            return state + " in liquid";
        }
        return state + (move.wasOnGround() ? " on the ground" : " in the air");
    }
}
