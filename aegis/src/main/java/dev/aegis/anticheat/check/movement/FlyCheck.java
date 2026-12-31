package dev.aegis.anticheat.check.movement;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.SimpleCheck;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.movement.Physics;

/**
 * Staying up without anything holding the player up.
 *
 * <p><b>Detects:</b> airborne ticks that end higher than gravity allows, which covers rising, hovering, gliding
 * without an elytra and jumping again in mid-air.
 *
 * <p><b>Looks similar but is legitimate:</b> landing, slime and beds, knockback, explosions, slow falling,
 * levitation, water, ladders, webs, honey, elytra, pistons, and falling slowly through a chunk that the
 * client has not loaded yet.
 *
 * <p><b>Handled by:</b> comparing with the previous tick's own fall speed, so any push the player received
 * earlier is already accounted for. Forces that act every tick suspend the check instead.
 */
public final class FlyCheck extends SimpleCheck {

    private static final int CHUNK_LOAD_TICKS = 200;
    /** The client gives up waiting for the world after 60 ticks. */
    private static final int WORLD_LOAD_TICKS = 80;

    private double tolerance;

    public FlyCheck() {
        super(new CheckInfo("fly", "Fly", null, CheckCategory.MOVEMENT,
            "Rising, hovering or falling too slowly with nothing underneath"));
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance");
    }

    @Override
    protected void inspect(TickContext context, CheckState state) {
        MovementSample move = context.movement();
        if (move == null || move.idle() || Exemptions.notFreeFalling(context.tracker())) {
            return;
        }
        if (move.onGround() && move.supportedNow() || move.startedOnGround()) {
            return; // landing, or a jump or step that JumpCheck and StepCheck judge
        }
        double allowed = Math.max(move.maxFall(), move.maxExternalUp());
        double excess = move.dy() - allowed - tolerance;
        if (excess <= 0.0 || waitingForChunk(context, move)) {
            return;
        }
        if (move.blockChangePending() && (move.onGround() || move.wasOnGround()) || move.nearSolidEntity()) {
            return; // standing on something the server has already moved or removed
        }
        failUnlessBlocksChange(context, state, excess,
            () -> format("%s with no block underneath: moved %+.3f blocks vertically in one tick, gravity allowed at most %+.3f.",
                move.dy() > 0.01 ? "Rose" : move.dy() > -0.01 ? "Hovered" : "Fell too slowly", move.dy(), allowed),
            () -> format("previous tick %+.3f | client claims ground: %s", move.previousDy(), move.onGround() ? "yes" : "no"));
    }

    /** A client whose chunk is missing sinks at a fixed speed; one that is still loading the world does not move at all. */
    private static boolean waitingForChunk(TickContext context, MovementSample move) {
        boolean motionless = move.dy() == 0.0 && move.horizontal() == 0.0;
        return motionless
            ? context.tracker().recently(MovementContext.RESPAWN, WORLD_LOAD_TICKS)
            : Math.abs(move.dy() - Physics.UNLOADED_CHUNK_FALL) < 0.005
                && context.tracker().recentlyAny(CHUNK_LOAD_TICKS, MovementContext.TELEPORT, MovementContext.RESPAWN);
    }
}
