package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;

/**
 * Attacking more often than fingers can click.
 *
 * <p><b>Detects:</b> an average attack rate above the limit, held for three seconds of the client's own time.
 *
 * <p><b>Looks similar but is legitimate:</b> short bursts of butterfly or drag clicking, packets bunched up by lag.
 *
 * <p><b>Handled by:</b> averaging over a long window and counting client ticks instead of server time.
 */
public final class ClickRateCheck extends Check<ClickRateCheck.State> {

    private static final int WINDOW_TICKS = 60;

    private double maxPerSecond;

    public ClickRateCheck() {
        super(new CheckInfo("autoclicker-rate", "AutoClicker", "(Rate)", CheckCategory.COMBAT,
            "Attacking more often per second than a person can keep up"));
    }

    /** Attacks per client tick over the window. */
    public static final class State extends CheckState {
        private final int[] perTick = new int[WINDOW_TICKS];
        private int lastTick;
        private int total;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void configure(CheckSettings settings) {
        maxPerSecond = settings.number("max-per-second");
    }

    @Override
    protected void inspect(TickContext context, State state) {
        int attacks = context.tick().attacks();
        if (attacks == 0 && state.total == 0) {
            state.lastTick = context.now();
            return;
        }
        for (int t = Math.max(state.lastTick + 1, context.now() - WINDOW_TICKS + 1); t <= context.now(); t++) {
            int slot = t % WINDOW_TICKS;
            state.total -= state.perTick[slot];
            state.perTick[slot] = 0;
        }
        state.lastTick = context.now();
        state.perTick[context.now() % WINDOW_TICKS] = attacks;
        state.total += attacks;
        double perSecond = state.total * 20.0 / WINDOW_TICKS;
        if (attacks > 0 && perSecond > maxPerSecond) {
            fail(context, state, 1.0,
                () -> format("Attacked %.1f times per second over the last 3 seconds; the limit is %.1f.", perSecond, maxPerSecond),
                () -> format("%d attack packets in %d client ticks", state.total, WINDOW_TICKS));
        }
    }
}
