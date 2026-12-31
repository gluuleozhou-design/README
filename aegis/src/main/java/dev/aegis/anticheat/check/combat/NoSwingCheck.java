package dev.aegis.anticheat.check.combat;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientAction;
import org.bukkit.GameMode;

/**
 * Attacking without swinging the arm.
 *
 * <p><b>Detects:</b> a client tick with an attack but no arm swing. Vanilla sends the swing right after the attack.
 *
 * <p><b>Looks similar but is legitimate:</b> spectators clicking an entity to watch through its eyes.
 *
 * <p><b>Handled by:</b> skipping spectators and accepting a swing anywhere in the tick.
 */
public final class NoSwingCheck extends SimpleCheck {

    public NoSwingCheck() {
        super(new CheckInfo("killaura-no-swing", "KillAura", "(No-Swing)", CheckCategory.COMBAT,
            "Attacking without the arm swing vanilla always sends"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        if (!context.tick().exact() || context.tick().attacks() == 0
            || context.player().getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        for (ClientAction action : context.tick().actions()) {
            if (action instanceof ClientAction.Swing) {
                return;
            }
        }
        fail(context, state, 1.0,
            () -> "Attacked an entity without swinging an arm in the same client tick, which vanilla always does.",
            () -> "attacks in the tick: " + context.tick().attacks());
    }
}
