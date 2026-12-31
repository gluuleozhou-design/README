package dev.aegis.anticheat.check.interaction;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientAction.DigType;

/**
 * Acting in the world from inside a container screen.
 *
 * <p><b>Detects:</b> attacking, digging or using items while a chest, furnace or other server-opened screen covers the
 * game. Vanilla handles no game input while a screen is open.
 *
 * <p><b>Looks similar but is legitimate:</b> clicking on in the moment the screen opens, or right after closing it.
 *
 * <p><b>Handled by:</b> counting a screen as open only once the client has acknowledged it, and as closed as soon as either
 * side closes or replaces it. The player's own inventory is never announced to the server and is not covered.
 */
public final class ContainerActionCheck extends SimpleCheck {

    public ContainerActionCheck() {
        super(new CheckInfo("container-action", "InvalidAction", "(Container-Open)", CheckCategory.INTERACTION,
            "Attacking, digging or using items while a container screen is open"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        if (!context.tick().containerOpen()) {
            return;
        }
        for (ClientAction action : context.tick().actions()) {
            String what = switch (action) {
                case ClientAction.Attack ignored -> "Attacked an entity";
                case ClientAction.Dig dig when dig.type() == DigType.START_DESTROY_BLOCK -> "Started digging a block";
                case ClientAction.UseOnBlock ignored -> "Right-clicked a block";
                case ClientAction.UseItem ignored -> "Used an item";
                default -> null;
            };
            if (what != null) {
                fail(context, state, 1.0,
                    () -> what + " while a container screen was open; vanilla ignores game input until it is closed.",
                    () -> "open: " + context.player().getOpenInventory().getType().name().toLowerCase(java.util.Locale.ROOT));
                return;
            }
        }
    }
}
