package dev.aegis.anticheat.check.movement;

import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementTracker;

/** Situations in which AEGIS does not model the physics and therefore does not judge them. */
final class Exemptions {

    private Exemptions() {
    }

    /** Movement that is not driven by walking physics at all. */
    static boolean externalForces(MovementTracker tracker) {
        return tracker.recently(MovementContext.FLIGHT, 5)
            || tracker.recently(MovementContext.VEHICLE, 5)
            || tracker.recently(MovementContext.GLIDING, 3)
            || tracker.recently(MovementContext.RIPTIDE, 3)
            || tracker.recently(MovementContext.PISTON, 3)
            || tracker.recently(MovementContext.SHULKER_BOX, 3)
            || tracker.recently(MovementContext.FISHING_ROD, 3);
    }

    /** Vertical movement that free fall does not describe. */
    static boolean notFreeFalling(MovementTracker tracker) {
        return externalForces(tracker)
            || tracker.recently(MovementContext.TELEPORT, 1)
            || tracker.recently(MovementContext.LEVITATION, 3)
            || tracker.recently(MovementContext.FLUID, 3)
            || tracker.recently(MovementContext.CLIMBING, 3)
            || tracker.recently(MovementContext.STICKY, 3)
            || tracker.recently(MovementContext.HONEY, 3);
    }
}
