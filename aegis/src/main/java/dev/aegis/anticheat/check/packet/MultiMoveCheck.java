package dev.aegis.anticheat.check.packet;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;

/**
 * Several movement packets in one client tick.
 *
 * <p><b>Detects:</b> more than one movement packet between two tick ends. Vanilla sends at most one. Extra ones are used to
 * fake critical hits, avoid fall damage or cover distance unnoticed.
 *
 * <p><b>Looks similar but is legitimate:</b> the position the client sends to confirm a teleport, lag.
 *
 * <p><b>Handled by:</b> teleport confirmations are recognised and not counted, and tick ends come from the client itself.
 */
public final class MultiMoveCheck extends SimpleCheck {

    public MultiMoveCheck() {
        super(new CheckInfo("multi-move", "BadPackets", "(Extra-Movement)", CheckCategory.PACKET,
            "Sending more than one movement packet per client tick"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        int packets = context.tick().movePackets();
        if (packets > 1 && context.tick().exact()) {
            fail(context, state, packets - 1.0,
                () -> format("Sent %d movement packets within one client tick; vanilla sends at most one.", packets),
                () -> "teleport confirmed in the same tick: " + (context.tick().teleported() ? "yes" : "no"));
        }
    }
}
