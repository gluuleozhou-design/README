package dev.aegis.anticheat.check.packet;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.packet.ClientTick;
import org.bukkit.Bukkit;

/**
 * Running the game faster than real time.
 *
 * <p><b>Detects:</b> more client ticks than 20 per second allow. Even a small speed-up is found, because the surplus adds up.
 *
 * <p><b>Looks similar but is legitimate:</b> lag, after which many ticks arrive at once; a client that froze and catches
 * up; a server tick rate changed with /tick rate.
 *
 * <p><b>Handled by:</b> keeping a clock that advances 50 ms per client tick and comparing it with real time. Lag only makes
 * that clock run late, never early. It is assumed to be as late as a real client can be: a tick runs after the last ping
 * the client answered, and after a freeze the client catches up on ten ticks at most. More lag than that cannot be
 * saved up and spent later.
 */
public final class TimerCheck extends Check<TimerCheck.State> {

    private static final long TICK_NANOS = 50_000_000L;
    /** The client runs at most this many overdue ticks in one frame and drops the rest. */
    private static final long MAX_BACKLOG_NANOS = 10 * TICK_NANOS;
    private static final int RATE_WINDOW = 100;

    private long drift;

    public TimerCheck() {
        super(new CheckInfo("timer", "Timer", null, CheckCategory.PACKET, "Running more client ticks than real time allows"));
    }

    /** The client's clock, in server nanoseconds. */
    public static final class State extends CheckState {
        private long clock;
        private final long[] arrivals = new long[RATE_WINDOW];
        private int ticks;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void configure(CheckSettings settings) {
        drift = (long) (settings.number("drift-ms") * 1_000_000.0);
    }

    @Override
    protected void inspect(TickContext context, State state) {
        ClientTick tick = context.tick();
        long now = tick.receivedNanos();
        int slot = state.ticks % RATE_WINDOW;
        long oldest = state.arrivals[slot];
        state.arrivals[slot] = now;
        state.ticks++;
        if (tick.ackedPingNanos() == 0L) {
            return;
        }
        long earliest = tick.ackedPingNanos() - MAX_BACKLOG_NANOS;
        if (Bukkit.getServerTickManager().getTickRate() != 20.0F) {
            state.clock = earliest;
            return;
        }
        state.clock = state.clock == 0L ? earliest : Math.max(state.clock + TICK_NANOS, earliest);
        long ahead = state.clock - now;
        if (ahead <= drift) {
            return;
        }
        state.clock -= TICK_NANOS; // this surplus tick has been accounted for
        double rate = state.ticks > RATE_WINDOW && now > oldest ? RATE_WINDOW * 1.0E9 / (now - oldest) : 0.0;
        fail(context, state, 1.0,
            () -> format("Client ran %.0f ms more game time than has passed in reality.", ahead / 1.0E6),
            () -> rate > 0.0 ? format("%.1f ticks per second over the last %d ticks, normal is 20.0", rate, RATE_WINDOW)
                : "too few ticks yet to measure a rate");
    }
}
