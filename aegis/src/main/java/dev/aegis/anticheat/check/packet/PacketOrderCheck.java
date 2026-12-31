package dev.aegis.anticheat.check.packet;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientAction.DigType;

/**
 * Acting after moving within the same tick.
 *
 * <p><b>Detects:</b> attacks, digs and item uses that arrive between a tick's movement packet and its end. Vanilla handles
 * mouse buttons first and moves afterwards, so nothing of the kind can follow the movement packet.
 *
 * <p><b>Looks similar but is legitimate:</b> actions at the start of the next tick, lag.
 *
 * <p><b>Handled by:</b> the client marks where one tick ends and the next begins, and the connection keeps packets in order.
 */
public final class PacketOrderCheck extends SimpleCheck {

    public PacketOrderCheck() {
        super(new CheckInfo("packet-order", "BadPackets", "(Order)", CheckCategory.PACKET,
            "Attacking, digging or using items after moving in the same client tick"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        if (!context.tick().exact() || context.tick().movePackets() == 0) {
            return;
        }
        for (ClientAction action : context.tick().actions()) {
            if (!action.afterMovement()) {
                continue;
            }
            String what = switch (action) {
                case ClientAction.Attack ignored -> "attack";
                case ClientAction.Dig dig when dig.type() == DigType.START_DESTROY_BLOCK -> "dig";
                case ClientAction.UseOnBlock ignored -> "block click";
                case ClientAction.UseItem ignored -> "item use";
                default -> null;
            };
            if (what != null) {
                fail(context, state, 1.0,
                    () -> "Sent its " + what + " after the movement packet of the same tick; vanilla always acts before it moves.",
                    () -> context.tick().actions().size() + " actions in the tick");
                return;
            }
        }
    }
}
