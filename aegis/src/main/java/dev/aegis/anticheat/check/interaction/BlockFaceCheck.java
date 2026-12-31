package dev.aegis.anticheat.check.interaction;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.EyeHeights;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.packet.ClientAction;
import java.util.Locale;

/**
 * Clicking the far side of a block.
 *
 * <p><b>Detects:</b> right-clicks on a face that points away from the player's eyes, such as the top of a block while
 * looking up at it from below. A line of sight can only enter a block through a face that points towards the viewer.
 *
 * <p><b>Looks similar but is legitimate:</b> having the eyes inside a block, odd shapes such as stairs and hoppers.
 *
 * <p><b>Handled by:</b> comparing with the exact hit point instead of the whole block, which works for any shape, and
 * skipping clicks the client reports as coming from inside.
 */
public final class BlockFaceCheck extends SimpleCheck {

    private double tolerance;

    public BlockFaceCheck() {
        super(new CheckInfo("block-face", "BlockInteract", "(Hidden-Face)", CheckCategory.INTERACTION,
            "Clicking a side of a block that faces away from the player"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || context.tick().actions().isEmpty() || context.tracker().recently(MovementContext.VEHICLE, 5)) {
            return;
        }
        for (ClientAction action : context.tick().actions()) {
            if (action instanceof ClientAction.UseOnBlock use && !use.inside()) {
                double front = Double.NEGATIVE_INFINITY;
                for (double eye : EyeHeights.possible(context.player(), context.tracker())) {
                    front = Math.max(front, (move.fromX() - use.hitX()) * use.face().x
                        + (move.fromY() + eye - use.hitY()) * use.face().y
                        + (move.fromZ() - use.hitZ()) * use.face().z);
                }
                double behind = -front;
                if (behind > tolerance) {
                    fail(context, state, 1.0,
                        () -> format("Clicked the %s face of a block from %.2f blocks behind it, where that face cannot be seen.",
                            use.face().name().toLowerCase(Locale.ROOT), behind),
                        () -> format("block %d %d %d", use.x(), use.y(), use.z()));
                }
            }
        }
    }
}
