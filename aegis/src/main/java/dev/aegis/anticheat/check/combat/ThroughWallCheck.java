package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.AttackAnalysis;
import dev.aegis.anticheat.movement.MovementContext;

/**
 * Hitting an entity through a wall.
 *
 * <p><b>Detects:</b> attacks along a line of sight that a solid block interrupts before it reaches the target.
 *
 * <p><b>Looks similar but is legitimate:</b> fighting around corners, blocks that were just placed or broken.
 *
 * <p><b>Handled by:</b> following the exact crosshair instead of the line between both players, requiring the
 * block to be clearly in front of the nearest place the target could have been, and pausing after nearby
 * block changes.
 */
public final class ThroughWallCheck extends SimpleCheck {

    public ThroughWallCheck() {
        super(new CheckInfo("killaura-through-wall", "KillAura", "(Through-Wall)", CheckCategory.COMBAT,
            "Attacking entities with a solid block in between"));
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        if (!context.tick().exact() || context.tracker().recently(MovementContext.BLOCK_CHANGE, 3)) {
            return;
        }
        for (AttackAnalysis attack : context.attacks()) {
            if (attack.obstructed()) {
                failUnlessBlocksChange(context, state, 1.0,
                    () -> format("Attacked %s although a solid block covers the line of sight in front of it.",
                        attack.target().getName()),
                    () -> format("target %.2f blocks along the crosshair, rewound %d ticks", attack.aimDistance(),
                        attack.rewindTicks()));
            }
        }
    }
}
