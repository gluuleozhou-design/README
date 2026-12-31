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
 * Walking up more than a player can.
 *
 * <p><b>Detects:</b> rising from one surface onto a higher one within a single tick by more than the player's
 * step height (0.6 blocks by default).
 *
 * <p><b>Looks similar but is legitimate:</b> slabs, stairs, snow and carpets, a changed step height attribute,
 * slime, knockback, pistons, and a block placed or removed next to the player.
 *
 * <p><b>Handled by:</b> reading the step height attribute and skipping ticks with outside forces or recent
 * block changes.
 */
public final class StepCheck extends SimpleCheck {

    private double tolerance;

    public StepCheck() {
        super(new CheckInfo("step", "Step", null, CheckCategory.MOVEMENT,
            "Climbing more than the step height in a single tick"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || !move.wasOnGround()) {
            return;
        }
        double allowed = Math.max(move.stepHeight(), Math.max(move.jumpMax(), move.maxExternalUp()));
        if (move.dy() <= allowed + tolerance
            || Exemptions.notFreeFalling(context.tracker())
            || context.tracker().recentlyAny(2, MovementContext.KNOCKBACK, MovementContext.EXPLOSION,
                MovementContext.BOUNCY, MovementContext.BLOCK_CHANGE)
            || !move.startedOnGround() || !move.supportedNow()) {
            return;
        }
        failUnlessBlocksChange(context, state, 1.0,
            () -> format("Climbed %.3f blocks onto a higher surface in one tick, but this player can step up at most %.3f.",
                move.dy(), move.stepHeight()),
            () -> format("horizontal %.3f b/t | jump strength %.3f", move.horizontal(), move.jumpMax()));
    }
}
