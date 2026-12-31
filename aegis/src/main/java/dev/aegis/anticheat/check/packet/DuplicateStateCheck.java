package dev.aegis.anticheat.check.packet;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientAction.CommandType;
import dev.aegis.anticheat.packet.ClientTick;

/**
 * Reporting a change that is no change.
 *
 * <p><b>Detects:</b> selecting the hotbar slot that is already selected, starting or stopping a sprint or sneak twice, and
 * ground-only movement packets that repeat the last one. Vanilla sends each of these only when the value changes.
 *
 * <p><b>Looks similar but is legitimate:</b> the first report after joining, respawning or changing worlds, when the client
 * starts over; hotbar changes made by the server; riding, which reports the view every tick.
 *
 * <p><b>Handled by:</b> comparing only with what the client itself sent last and forgetting that on every respawn.
 */
public final class DuplicateStateCheck extends Check<DuplicateStateCheck.State> {

    public DuplicateStateCheck() {
        super(new CheckInfo("duplicate-state", "BadPackets", "(Duplicate-State)", CheckCategory.PACKET,
            "Repeating slot, sprint, sneak or ground reports that did not change"));
    }

    /** What the client last reported. */
    public static final class State extends CheckState {
        private int slot = -1;
        private CommandType sprint;
        private CommandType sneak;
        private boolean groundKnown;
        private boolean onGround;
        private boolean collided;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void inspect(TickContext context, State state) {
        ClientTick tick = context.tick();
        if (tick.respawned() || tick.worldChangePending() || context.tracker().recently(MovementContext.RESPAWN, 1)) {
            state.sprint = null;
            state.sneak = null;
            state.groundKnown = false;
        }
        for (ClientAction action : tick.actions()) {
            if (action instanceof ClientAction.SelectSlot select) {
                if (select.slot() == state.slot) {
                    report(context, state, format("hotbar slot %d", select.slot() + 1));
                }
                state.slot = select.slot();
            } else if (action instanceof ClientAction.Command command) {
                switch (command.type()) {
                    case START_SPRINTING, STOP_SPRINTING -> {
                        if (command.type() == state.sprint) {
                            report(context, state, command.type() == CommandType.START_SPRINTING ? "sprint start" : "sprint stop");
                        }
                        state.sprint = command.type();
                    }
                    case PRESS_SHIFT_KEY, RELEASE_SHIFT_KEY -> {
                        if (command.type() == state.sneak) {
                            report(context, state, command.type() == CommandType.PRESS_SHIFT_KEY ? "sneak start" : "sneak stop");
                        }
                        state.sneak = command.type();
                    }
                    default -> {
                        // may repeat freely
                    }
                }
            }
        }
        if (tick.movePackets() == 0) {
            return;
        }
        boolean groundOnly = tick.movePackets() == 1 && !tick.hasPosition() && !tick.hasRotation();
        if (groundOnly && tick.exact() && state.groundKnown && tick.onGround() == state.onGround
            && tick.horizontalCollision() == state.collided) {
            report(context, state, "ground state");
        }
        state.groundKnown = true;
        state.onGround = tick.onGround();
        state.collided = tick.horizontalCollision();
    }

    private void report(TickContext context, State state, String what) {
        fail(context, state, 1.0,
            () -> "Reported the same " + what + " twice in a row; vanilla only reports it when it changes.",
            () -> "previous report was identical");
    }
}
