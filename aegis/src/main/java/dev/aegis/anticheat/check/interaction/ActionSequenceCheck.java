package dev.aegis.anticheat.check.interaction;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientAction.DigType;

/**
 * Hitting an entity and touching a block at once.
 *
 * <p><b>Detects:</b> an attack together with a block click or the start of a dig in one client tick. The crosshair is
 * evaluated once per tick and is either on an entity or on a block, never both.
 *
 * <p><b>Looks similar but is legitimate:</b> quickly alternating between both, lag bunching packets together.
 *
 * <p><b>Handled by:</b> using the client's own tick ends instead of time.
 */
public final class ActionSequenceCheck extends SimpleCheck {

    public ActionSequenceCheck() {
        super(new CheckInfo("action-sequence", "InvalidAction", "(Attack-And-Block)", CheckCategory.INTERACTION,
            "Attacking an entity and clicking a block in the same client tick"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        if (!context.tick().exact() || context.tick().attacks() == 0) {
            return;
        }
        for (ClientAction action : context.tick().actions()) {
            boolean placed = action instanceof ClientAction.UseOnBlock;
            boolean dug = action instanceof ClientAction.Dig dig && dig.type() == DigType.START_DESTROY_BLOCK;
            if (placed || dug) {
                fail(context, state, 1.0,
                    () -> "Attacked an entity and " + (placed ? "right-clicked" : "started digging")
                        + " a block in the same client tick; the crosshair can only be on one of them.",
                    () -> context.tick().actions().size() + " actions in the tick");
                return;
            }
        }
    }
}
