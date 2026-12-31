package dev.aegis.anticheat.check.interaction;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientAction;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;

/**
 * Breaking a block faster than the tool can.
 *
 * <p><b>Detects:</b> fewer client ticks between starting and finishing a block than its breaking speed requires. The
 * server itself accepts up to 30% too fast, so this happens without any correction.
 *
 * <p><b>Looks similar but is legitimate:</b> haste, efficiency and tool changes while digging, landing on the
 * ground half-way, creative mode, instant-break blocks.
 *
 * <p><b>Handled by:</b> asking the server for the real breaking speed on every tick of the dig and judging with the
 * fastest value seen. Time is counted in client ticks, so lag does not shorten it.
 */
public final class FastBreakCheck extends Check<FastBreakCheck.State> {

    private double tolerance;

    public FastBreakCheck() {
        super(new CheckInfo("fast-break", "FastBreak", null, CheckCategory.INTERACTION,
            "Finishing blocks sooner than tool, effects and hardness allow"));
    }

    /** The block being dug. */
    public static final class State extends CheckState {
        private Block block;
        private Material type;
        private int startedAt;
        private double fastest;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void configure(CheckSettings settings) {
        tolerance = settings.number("tolerance-ticks");
    }

    @Override
    protected void inspect(TickContext context, State state) {
        if (state.block != null && state.block.getType() == state.type) {
            state.fastest = Math.max(state.fastest, state.block.getBreakSpeed(context.player()));
        }
        for (ClientAction action : context.tick().actions()) {
            if (action instanceof ClientAction.Dig dig) {
                switch (dig.type()) {
                    case START_DESTROY_BLOCK -> start(context, state, dig);
                    case STOP_DESTROY_BLOCK -> finish(context, state, dig);
                    default -> state.block = null;
                }
            }
        }
    }

    private void start(TickContext context, State state, ClientAction.Dig dig) {
        state.block = null;
        if (context.player().getGameMode() == GameMode.CREATIVE
            || !context.player().getWorld().isChunkLoaded(dig.x() >> 4, dig.z() >> 4)) {
            return;
        }
        Block block = context.player().getWorld().getBlockAt(dig.x(), dig.y(), dig.z());
        if (!block.getType().isAir()) { // already gone when it broke instantly
            state.block = block;
            state.type = block.getType();
            state.startedAt = context.now();
            state.fastest = block.getBreakSpeed(context.player());
        }
    }

    private void finish(TickContext context, State state, ClientAction.Dig dig) {
        Block block = state.block;
        state.block = null;
        if (block == null || block.getX() != dig.x() || block.getY() != dig.y() || block.getZ() != dig.z()
            || state.fastest <= 0.0 || state.fastest >= 1.0) {
            return;
        }
        int taken = context.now() - state.startedAt;
        double needed = Math.ceil(1.0 / state.fastest - 1.0E-4);
        if (taken + tolerance >= needed) {
            return;
        }
        String type = state.type.getKey().getKey();
        fail(context, state, 1.0,
            () -> format("Broke %s in %d ticks, but the held item needs at least %.0f ticks for it.", type, taken, needed),
            () -> format("holding %s | block %d %d %d", context.player().getInventory().getItemInMainHand().getType().getKey().getKey(),
                dig.x(), dig.y(), dig.z()));
    }
}
