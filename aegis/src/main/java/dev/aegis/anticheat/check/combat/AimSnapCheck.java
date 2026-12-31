package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.Geometry;
import dev.aegis.anticheat.movement.MovementContext;

/**
 * Turning to a target for exactly one attack and turning straight back.
 *
 * <p><b>Detects:</b> a large turn in the tick of an attack that is undone within two ticks. Auras do this to aim on
 * the server's side while the player keeps looking elsewhere.
 *
 * <p><b>Looks similar but is legitimate:</b> flicking onto a target, spinning, teleports that change the view.
 *
 * <p><b>Handled by:</b> requiring the view to return almost exactly to where it was, repeatedly. A flick stays on or
 * near the target and a spin carries on.
 */
public final class AimSnapCheck extends Check<AimSnapCheck.State> {

    private static final int RETURN_TICKS = 2;

    private double minTurn;
    private double returnTolerance;

    public AimSnapCheck() {
        super(new CheckInfo("aim-snap", "Aim", "(Snap-Back)", CheckCategory.COMBAT,
            "Turning to a target for one attack and straight back again"));
    }

    /** The turn that is waiting to be undone. */
    public static final class State extends CheckState {
        private float originalYaw;
        private double turn;
        private int turnedAt;
        private boolean pending;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void configure(CheckSettings settings) {
        minTurn = settings.number("min-turn");
        returnTolerance = settings.number("return-tolerance");
    }

    @Override
    protected void inspect(TickContext context, State state) {
        if (context.tracker().recentlyAny(3, MovementContext.TELEPORT, MovementContext.VEHICLE)) {
            state.pending = false;
            return;
        }
        float yaw = context.tracker().yaw();
        float before = context.tracker().previousYaw();
        if (state.pending) {
            int elapsed = context.now() - state.turnedAt;
            if (elapsed <= RETURN_TICKS && Geometry.angleBetween(yaw, state.originalYaw) <= returnTolerance) {
                state.pending = false;
                fail(context, state, 1.0,
                    () -> format("Turned %.0f degrees to attack and turned back to within %.1f degrees of the old view %s.",
                        state.turn, Geometry.angleBetween(yaw, state.originalYaw), elapsed == 1 ? "one tick later" : elapsed + " ticks later"),
                    () -> format("yaw before %.1f, after %.1f", state.originalYaw, yaw));
            } else if (elapsed >= RETURN_TICKS) {
                state.pending = false;
            }
        }
        double turn = Geometry.angleBetween(before, yaw);
        if (context.tick().attacks() > 0 && turn >= minTurn) {
            state.originalYaw = before;
            state.turn = turn;
            state.turnedAt = context.now();
            state.pending = true;
        }
    }
}
