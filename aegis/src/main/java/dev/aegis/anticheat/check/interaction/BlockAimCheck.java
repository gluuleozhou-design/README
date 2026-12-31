package dev.aegis.anticheat.check.interaction;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.EyeHeights;
import dev.aegis.anticheat.combat.Geometry;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.packet.ClientAction;

/**
 * Clicking a point on a block that the player is not looking at.
 *
 * <p><b>Detects:</b> right-clicks whose reported hit point lies away from the crosshair. The client computes that
 * point by following the crosshair, so it always lies on it. Scaffolds that place without turning, or that
 * invent a hit point, miss it.
 *
 * <p><b>Looks similar but is legitimate:</b> turning quickly while placing, sneaking.
 *
 * <p><b>Handled by:</b> using position and rotation of the same client tick and accepting every eye height the client
 * may have had.
 */
public final class BlockAimCheck extends SimpleCheck {

    private double tolerance;

    public BlockAimCheck() {
        super(new CheckInfo("block-aim", "BlockInteract", "(Off-Crosshair)", CheckCategory.INTERACTION,
            "Clicking a point on a block that is not under the crosshair"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || !context.tick().exact() || context.tick().actions().isEmpty()
            || context.tracker().recently(MovementContext.VEHICLE, 5)) {
            return;
        }
        for (ClientAction action : context.tick().actions()) {
            if (action instanceof ClientAction.UseOnBlock use) {
                double[] direction = Geometry.direction(context.tracker().yaw(), context.tracker().pitch());
                double closest = Double.POSITIVE_INFINITY;
                for (double eye : EyeHeights.possible(context.player(), context.tracker())) {
                    closest = Math.min(closest, Geometry.distanceToRay(move.fromX(), move.fromY() + eye, move.fromZ(),
                        direction, use.hitX(), use.hitY(), use.hitZ()));
                }
                double miss = closest;
                if (miss > tolerance) {
                    fail(context, state, 1.0,
                        () -> format("Clicked a point on a block %.2f blocks away from the crosshair; vanilla only clicks what it aims at.", miss),
                        () -> format("block %d %d %d, face %s | yaw %.1f, pitch %.1f", use.x(), use.y(), use.z(), use.face(),
                            context.tracker().yaw(), context.tracker().pitch()));
                }
            }
        }
    }
}
