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
 * Leaving the ground in a way a jump cannot.
 *
 * <p><b>Detects:</b> an upward take-off that is stronger than the player's jump, or a tiny hop. A vanilla jump
 * always starts at exactly the jump strength, so a partial one needs a reason.
 *
 * <p><b>Looks similar but is legitimate:</b> jump boost, honey, low ceilings, stepping onto slabs, knockback,
 * explosions, slime, webs, liquids, blocks appearing underneath.
 *
 * <p><b>Handled by:</b> using the player's real jump strength, checking the space above the head, and leaving
 * anything that ends on top of a block to {@link StepCheck}.
 */
public final class JumpCheck extends SimpleCheck {

    private double tolerance;

    public JumpCheck() {
        super(new CheckInfo("jump", "InvalidJump", null, CheckCategory.MOVEMENT,
            "Taking off higher or lower than a vanilla jump"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || !move.wasOnGround() || move.dy() <= tolerance) {
            return;
        }
        boolean tooHigh = move.dy() > move.jumpMax() + tolerance;
        boolean tooLow = move.dy() < move.jumpMin() - tolerance;
        if (!tooHigh && !tooLow || move.dy() <= move.maxExternalUp() + tolerance
            || Exemptions.notFreeFalling(context.tracker())
            || context.tracker().recentlyAny(2, MovementContext.KNOCKBACK, MovementContext.EXPLOSION,
                MovementContext.BOUNCY, MovementContext.BLOCK_CHANGE)
            || !move.startedOnGround() || move.supportedNow()) {
            return;
        }
        if (tooLow && move.ceilingAbove()) {
            return;
        }
        failUnlessBlocksChange(context, state, 1.0,
            () -> tooHigh
                ? format("Left the ground rising %.3f blocks in one tick, but this player's jump rises at most %.3f.",
                    move.dy(), move.jumpMax())
                : format("Left the ground with a %.3f block hop under open sky, but a jump always starts at %.3f.",
                    move.dy(), move.jumpMin()),
            () -> format("horizontal %.3f b/t | sprinting: %s", move.horizontal(), move.sprinting() ? "yes" : "no"));
    }
}
