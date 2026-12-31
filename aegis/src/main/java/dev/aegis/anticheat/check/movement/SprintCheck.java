package dev.aegis.anticheat.check.movement;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementTracker;
import dev.aegis.anticheat.packet.ClientTick;

/**
 * Sprinting without walking forward.
 *
 * <p><b>Detects:</b> the client reporting that it sprints while its own key report says forward is not held.
 * Vanilla ends a sprint in the very tick forward input stops, before it sends either report.
 *
 * <p><b>Looks similar but is legitimate:</b> swimming, which keeps sprinting without input; riding, where sprint
 * changes are not reported; a sprint that ends one tick later.
 *
 * <p><b>Handled by:</b> skipping those states and requiring several ticks in a row.
 */
public final class SprintCheck extends Check<SprintCheck.State> {

    private static final int TICKS_IN_A_ROW = 3;

    public SprintCheck() {
        super(new CheckInfo("sprint", "InvalidSprint", null, CheckCategory.MOVEMENT,
            "Sprinting sideways, backwards or without any forward input"));
    }

    /** Counts consecutive ticks of sprinting without forward input. */
    public static final class State extends CheckState {
        private int ticks;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void inspect(TickContext context, State state) {
        ClientTick tick = context.tick();
        MovementTracker tracker = context.tracker();
        boolean forward = tick.pressed(ClientTick.FORWARD) && !tick.pressed(ClientTick.BACKWARD);
        if (context.movement() == null || !tick.exact() || !tick.inputKnown() || forward || !tracker.clientSprinting()
            || context.player().isSwimming()
            || tracker.recentlyAny(5, MovementContext.VEHICLE, MovementContext.FLUID, MovementContext.TELEPORT)) {
            state.ticks = 0;
            return;
        }
        if (++state.ticks < TICKS_IN_A_ROW) {
            return;
        }
        fail(context, state, 1.0,
            () -> format("Kept sprinting for %d ticks without holding forward; vanilla stops a sprint in the same tick.",
                state.ticks),
            () -> "keys held: " + keys(tick) + format(" | moved %.3f b/t", context.movement().horizontal()));
    }

    private static String keys(ClientTick tick) {
        StringBuilder keys = new StringBuilder();
        append(keys, tick.pressed(ClientTick.FORWARD), "forward");
        append(keys, tick.pressed(ClientTick.BACKWARD), "back");
        append(keys, tick.pressed(ClientTick.LEFT), "left");
        append(keys, tick.pressed(ClientTick.RIGHT), "right");
        append(keys, tick.pressed(ClientTick.JUMP), "jump");
        return keys.isEmpty() ? "none" : keys.toString();
    }

    private static void append(StringBuilder keys, boolean pressed, String name) {
        if (pressed) {
            keys.append(keys.isEmpty() ? "" : "+").append(name);
        }
    }
}
