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
import dev.aegis.anticheat.movement.MovementTracker;

/**
 * Changing velocity faster than input can, without necessarily being too fast.
 *
 * <p><b>Detects:</b> a change of direction or sudden stop larger than one tick of input allows. Registered
 * twice, for the air (where input adds at most 0.026 blocks per tick) and for the ground.
 *
 * <p><b>Looks similar but is legitimate:</b> hitting a wall, attacking (which slows the attacker down),
 * sneaking at an edge, knockback, crowds, mixed or slowing ground, webs, liquids, teleports.
 *
 * <p><b>Handled by:</b> only judging ticks whose carried velocity is known exactly, and skipping the listed
 * cases. Movement that is also too fast is left to {@link SpeedCheck}, so one cause raises one flag.
 */
public final class DirectionCheck extends SimpleCheck {

    private final boolean airborne;
    private double tolerance;

    private DirectionCheck(CheckInfo info, boolean airborne) {
        super(info);
        this.airborne = airborne;
    }

    public static DirectionCheck inAir() {
        return new DirectionCheck(new CheckInfo("air-control", "AirMovement", null, CheckCategory.MOVEMENT,
            "Changing direction in mid-air faster than air control allows"), true);
    }

    public static DirectionCheck onGround() {
        return new DirectionCheck(new CheckInfo("acceleration", "Acceleration", null, CheckCategory.MOVEMENT,
            "Starting, stopping or turning on the ground faster than input and friction allow"), false);
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || move.idle() || move.wasOnGround() == airborne || !move.carryExact()) {
            return;
        }
        double allowed = move.acceleration() + move.jumpBoost() + tolerance;
        double deviation = move.deviation();
        if (deviation <= allowed || move.horizontal() > move.maxHorizontal() + tolerance || unreliable(context.tracker())
            || move.wallContact()) {
            return;
        }
        double limit = allowed + move.entityPush();
        double excess = deviation - limit;
        if (excess <= 0.0) {
            return;
        }
        failUnlessBlocksChange(context, state, excess,
            () -> format("Velocity changed by %.3f blocks per tick %s, but input can change it by at most %.3f there.",
                deviation, airborne ? "in mid-air" : "on the ground", limit),
            () -> format("moved %.3f b/t, momentum was %.3f b/t | sprinting: %s", move.horizontal(), move.carriedSpeed(),
                move.sprinting() ? "yes" : "no"));
    }

    private boolean unreliable(MovementTracker tracker) {
        return Exemptions.externalForces(tracker)
            || tracker.recently(MovementContext.COLLISION, 2)
            || tracker.recently(MovementContext.ATTACK, 2)
            || tracker.recently(MovementContext.TELEPORT, 2)
            || tracker.recently(MovementContext.STICKY, 3)
            || tracker.recently(MovementContext.CLIMBING, 3)
            || tracker.recently(MovementContext.FLUID, 3)
            || tracker.recently(MovementContext.BOUNCY, 3)
            || tracker.recently(MovementContext.HONEY, 3)
            || tracker.recently(MovementContext.BLOCK_CHANGE, 2)
            || !airborne && tracker.recently(MovementContext.SNEAKING, 3);
    }
}
