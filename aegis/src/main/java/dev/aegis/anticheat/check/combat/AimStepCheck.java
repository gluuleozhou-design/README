package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.movement.MovementContext;

/**
 * Aiming in steps no mouse produces.
 *
 * <p><b>Detects:</b> vertical view changes during combat that share no common step size. The client turns by whole
 * mouse counts multiplied with a constant from the sensitivity slider, so real changes are all multiples of
 * one number. Rotations calculated towards a target are not.
 *
 * <p><b>Looks similar but is legitimate:</b> the cinematic camera, zoom mods, controllers and changing the
 * sensitivity in the middle of a fight.
 *
 * <p><b>Handled by:</b> only sampling around attacks, comparing many pairs, and needing several bad windows in a
 * row. Smooth-camera and controller users in combat can still be flagged, so treat this as a hint, not proof.
 */
public final class AimStepCheck extends Check<AimStepCheck.State> {

    static final int WINDOW = 40;
    private static final int COMBAT_TICKS = 40;
    private static final double MAX_DELTA = 10.0;

    private double minShare;

    public AimStepCheck() {
        super(new CheckInfo("aim-step", "Aim", "(Unnatural-Step)", CheckCategory.COMBAT,
            "View changes in combat that match no mouse sensitivity"));
    }

    /** Vertical view changes collected during combat. */
    public static final class State extends CheckState {
        private final double[] deltas = new double[WINDOW];
        private int count;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void configure(CheckSettings settings) {
        minShare = settings.number("min-matching-share");
    }

    @Override
    protected void inspect(TickContext context, State state) {
        if (!context.tick().hasRotation() || !context.tracker().recently(MovementContext.ATTACK, COMBAT_TICKS)
            || context.tracker().recently(MovementContext.TELEPORT, 2)) {
            return;
        }
        float pitch = context.tracker().pitch();
        double delta = Math.abs((double) pitch - context.tracker().previousPitch());
        // At the vertical limits the view is cut off, which breaks the step for everyone.
        if (delta == 0.0 || delta > MAX_DELTA || Math.abs(pitch) >= 89.9F || Math.abs(context.tracker().previousPitch()) >= 89.9F) {
            return;
        }
        state.deltas[state.count++] = delta;
        if (state.count < WINDOW) {
            return;
        }
        state.count = 0;
        double share = MouseStep.matchingShare(state.deltas);
        if (share < minShare) {
            fail(context, state, 1.0,
                () -> format("Only %.0f%% of %d view changes in combat share a common mouse step; real mouse input is close to 100%%.",
                    share * 100.0, WINDOW),
                () -> format("needed %.0f%% | cinematic camera, zoom mods and controllers can also cause this", minShare * 100.0));
        }
    }
}
