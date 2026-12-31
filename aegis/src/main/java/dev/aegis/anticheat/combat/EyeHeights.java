package dev.aegis.anticheat.combat;

import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementTracker;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;

/**
 * The eye heights a client may have had when it acted.
 *
 * <p>The client changes pose on its own and the server follows a moment later, so around a change more than
 * one height is plausible. Distance and aim checks accept whichever fits best.
 */
public final class EyeHeights {

    private static final double STANDING = 1.62F;
    private static final double SNEAKING = 1.27F;
    private static final double LYING = 0.4F;
    private static final int POSE_CHANGE_TICKS = 5;

    private EyeHeights() {
    }

    public static double[] possible(Player player, MovementTracker tracker) {
        double scale = tracker.scale();
        Pose pose = player.getPose();
        boolean lying = pose == Pose.SWIMMING || pose == Pose.FALL_FLYING || pose == Pose.SPIN_ATTACK
            || tracker.recentlyAny(POSE_CHANGE_TICKS, MovementContext.GLIDING, MovementContext.RIPTIDE);
        boolean sneaking = pose == Pose.SNEAKING || tracker.recently(MovementContext.SNEAKING, POSE_CHANGE_TICKS);
        if (lying) {
            return new double[] {STANDING * scale, SNEAKING * scale, LYING * scale};
        }
        if (sneaking) {
            return new double[] {STANDING * scale, SNEAKING * scale};
        }
        return new double[] {STANDING * scale};
    }
}
