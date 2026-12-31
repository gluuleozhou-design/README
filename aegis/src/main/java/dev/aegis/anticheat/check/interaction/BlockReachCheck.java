package dev.aegis.anticheat.check.interaction;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.EyeHeights;
import dev.aegis.anticheat.combat.Geometry;
import dev.aegis.anticheat.data.LaggedValue;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientAction.DigType;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;

/**
 * Digging or using blocks from too far away.
 *
 * <p><b>Detects:</b> a block whose nearest point lies outside the player's block interaction range (4.5 blocks in
 * survival) from where the client stood when it acted.
 *
 * <p><b>Looks similar but is legitimate:</b> creative mode and range attributes, sneaking, moving away while
 * digging, teleports.
 *
 * <p><b>Handled by:</b> measuring from the client's own position of the same tick, so ping does not matter, and
 * reading the range attribute with its delay.
 */
public final class BlockReachCheck extends Check<BlockReachCheck.State> {

    private double tolerance;

    public BlockReachCheck() {
        super(new CheckInfo("block-reach", "BlockReach", null, CheckCategory.INTERACTION,
            "Digging or using blocks beyond the interaction range"));
    }

    /** The interaction range as the client knows it. */
    public static final class State extends CheckState {
        private final LaggedValue range = new LaggedValue();
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, State state) {
        AttributeInstance attribute = context.player().getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        state.range.sample(attribute == null ? 4.5 : attribute.getValue(), Bukkit.getCurrentTick(), context.tick().ackedServerTick());
        MovementSample move = context.movement();
        if (move == null || context.tick().actions().isEmpty() || context.tracker().recently(MovementContext.VEHICLE, 5)) {
            return;
        }
        for (ClientAction action : context.tick().actions()) {
            if (action instanceof ClientAction.Dig dig && dig.type() != DigType.ABORT_DESTROY_BLOCK) {
                judge(context, state, move, dig.x(), dig.y(), dig.z(), dig.type() == DigType.START_DESTROY_BLOCK ? "Started digging" : "Finished digging");
            } else if (action instanceof ClientAction.UseOnBlock use) {
                judge(context, state, move, use.x(), use.y(), use.z(), "Right-clicked");
            }
        }
    }

    private void judge(TickContext context, State state, MovementSample move, int x, int y, int z, String what) {
        double closest = Double.POSITIVE_INFINITY;
        for (double eye : EyeHeights.possible(context.player(), context.tracker())) {
            closest = Math.min(closest, Geometry.distanceToBox(move.fromX(), move.fromY() + eye, move.fromZ(),
                x, y, z, x + 1.0, y + 1.0, z + 1.0));
        }
        double distance = closest;
        if (distance > state.range.max() + tolerance) {
            fail(context, state, 1.0,
                () -> format("%s a block %.2f blocks away, outside the permitted interaction range of %.2f blocks.",
                    what, distance, state.range.max()),
                () -> format("block %d %d %d", x, y, z));
        }
    }
}
