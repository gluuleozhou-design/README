package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientAction;

/**
 * Hitting several entities in one client tick.
 *
 * <p><b>Detects:</b> attack packets for different entities between two tick ends. The client picks the entity
 * under its crosshair once per tick, so every click in that tick hits the same one.
 *
 * <p><b>Looks similar but is legitimate:</b> sweeping attacks, which the server spreads itself from one packet;
 * packets bunching up after lag.
 *
 * <p><b>Handled by:</b> counting packets instead of damage, and using the client's own tick ends instead of time.
 */
public final class MultiTargetCheck extends SimpleCheck {

    public MultiTargetCheck() {
        super(new CheckInfo("killaura-multi-target", "KillAura", "(Multi-Target)", CheckCategory.COMBAT,
            "Attacking more than one entity in the same client tick"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        if (!context.tick().exact() || context.tick().attacks() < 2) {
            return;
        }
        int targets = (int) context.tick().actions().stream()
            .filter(ClientAction.Attack.class::isInstance)
            .mapToInt(action -> ((ClientAction.Attack) action).entityId())
            .distinct()
            .count();
        if (targets > 1) {
            fail(context, state, targets - 1.0,
                () -> format("Attacked %d different entities within a single client tick; the crosshair can only be on one.", targets),
                () -> format("%d attack packets in the tick", context.tick().attacks()));
        }
    }
}
