package dev.aegis.anticheat.check.interaction;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientTick;

/**
 * Clicking inventory slots while holding movement keys.
 *
 * <p><b>Detects:</b> slot clicks in a tick where the client reports movement keys pressed both before and after. Opening
 * any screen makes vanilla let go of every key first.
 *
 * <p><b>Looks similar but is legitimate:</b> sliding on after opening the inventory, a click in the instant a chest
 * opens.
 *
 * <p><b>Handled by:</b> reading the reported keys instead of the movement, and ignoring ticks in which the keys are being
 * released. Convenience mods that allow walking in menus are flagged as well, because they do exactly this.
 */
public final class InventoryMoveCheck extends Check<InventoryMoveCheck.State> {

    public InventoryMoveCheck() {
        super(new CheckInfo("inventory-move", "InventoryMove", null, CheckCategory.INTERACTION,
            "Clicking inventory slots while movement keys are held"));
    }

    /** Keys held at the end of the previous tick. */
    public static final class State extends CheckState {
        private int previousInput;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void inspect(TickContext context, State state) {
        ClientTick tick = context.tick();
        int held = state.previousInput & tick.input() & ClientTick.MOVEMENT_KEYS;
        state.previousInput = tick.input();
        if (held == 0 || !tick.exact() || !tick.inputKnown() || tick.actions().isEmpty()) {
            return;
        }
        for (ClientAction action : tick.actions()) {
            if (action instanceof ClientAction.InventoryClick click) {
                fail(context, state, 1.0,
                    () -> "Clicked an inventory slot while holding movement keys, which vanilla releases when a screen opens.",
                    () -> format("container %d, slot %d", click.containerId(), click.slot()));
                return;
            }
        }
    }
}
