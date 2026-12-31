package dev.aegis.anticheat.check.packet;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;

/**
 * Looking further up or down than straight.
 *
 * <p><b>Detects:</b> a vertical view angle beyond 90 degrees. The client cuts its own angle off at that limit.
 *
 * <p><b>Looks similar but is legitimate:</b> angles set by a server teleport, which the client only echoes.
 *
 * <p><b>Handled by:</b> judging movement packets only, not teleport confirmations.
 */
public final class InvalidPitchCheck extends SimpleCheck {

    public InvalidPitchCheck() {
        super(new CheckInfo("invalid-pitch", "BadPackets", "(Pitch)", CheckCategory.PACKET,
            "Reporting a vertical view angle beyond 90 degrees"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        float pitch = context.tick().pitch();
        if (context.tick().hasRotation() && Math.abs(pitch) > 90.0F) {
            fail(context, state, 1.0,
                () -> format("Reported a vertical view angle of %.1f degrees; the client cannot look beyond 90.", pitch),
                () -> format("yaw %.1f", context.tick().yaw()));
        }
    }
}
