package dev.aegis.anticheat.check.movement;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.movement.MovementTracker;

/**
 * Claiming to stand on the ground while in the air.
 *
 * <p><b>Detects:</b> movement packets marked "on ground" with nothing solid within 0.05 blocks below the feet.
 * The server trusts that mark when it works out fall damage.
 *
 * <p><b>Looks similar but is legitimate:</b> a block that was just broken, moved or refused by the server while
 * the client still stands on its own copy, boats and shulkers, pistons, teleports.
 *
 * <p><b>Handled by:</b> using the server's exact collision shapes, and waiting until the client has acknowledged
 * every nearby block change before believing the server's view.
 */
public final class NoFallCheck extends SimpleCheck {

    /** Long enough for the server's answer to a refused block placement to arrive on a slow connection. */
    private static final int PLACE_TICKS = 20;

    public NoFallCheck() {
        super(new CheckInfo("nofall", "NoFall", null, CheckCategory.MOVEMENT,
            "Claiming to be on the ground while nothing is underneath"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        MovementTracker tracker = context.tracker();
        if (move == null || !move.groundClaimed() || tracker.recently(MovementContext.FLIGHT, 5) || move.supportedNow()) {
            return;
        }
        if (move.blockChangePending() || tracker.recently(MovementContext.PLACE, PLACE_TICKS)
            || tracker.recentlyAny(3, MovementContext.VEHICLE, MovementContext.PISTON, MovementContext.SHULKER_BOX,
                MovementContext.TELEPORT,
                MovementContext.BLOCK_CHANGE, MovementContext.CLIMBING, MovementContext.STICKY)
            || move.nearSolidEntity()) {
            return;
        }
        failUnlessBlocksChange(context, state, 1.0,
            () -> "Client reported standing on the ground, but no solid block or entity is within 0.05 blocks below its feet.",
            () -> format("vertical %+.3f b/t | height %.3f | server fall distance %.2f blocks", move.dy(), move.y(),
                context.player().getFallDistance()));
    }
}
