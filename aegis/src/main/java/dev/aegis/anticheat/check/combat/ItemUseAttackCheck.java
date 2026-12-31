package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import org.bukkit.entity.Player;

/**
 * Attacking while eating, drinking, blocking or drawing a bow.
 *
 * <p><b>Detects:</b> attacks during an item use that has been running for several ticks and that the client has not
 * ended. Vanilla throws away attack clicks while an item is in use.
 *
 * <p><b>Looks similar but is legitimate:</b> attacking and raising a shield in the same tick, attacking right after
 * letting go, a use ended by switching slots or by an axe hit.
 *
 * <p><b>Handled by:</b> asking only after the server has processed that tick's packets, so a use the client ended
 * is already over, and by ignoring uses that have only just begun.
 */
public final class ItemUseAttackCheck extends SimpleCheck {

    private static final int MIN_USE_TICKS = 5;

    public ItemUseAttackCheck() {
        super(new CheckInfo("killaura-item-use", "KillAura", "(Item-Use)", CheckCategory.COMBAT,
            "Attacking while using an item, which vanilla blocks"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        Player player = context.player();
        if (context.tick().attacks() == 0 || !player.hasActiveItem() || player.getActiveItemUsedTime() < MIN_USE_TICKS) {
            return;
        }
        fail(context, state, 1.0,
            () -> format("Attacked while still using %s; vanilla ignores attack clicks until the item is released.",
                player.getActiveItem().getType().getKey().getKey()),
            () -> format("item in use for %d ticks", player.getActiveItemUsedTime()));
    }
}
