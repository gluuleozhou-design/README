package dev.aegis.anticheat.check;

import java.util.function.Supplier;

/**
 * One detection.
 *
 * <p>A check is shared by all players; anything it remembers about a player lives in its state object. It
 * runs on the main thread once per client tick, right after the server handled that tick's packets.
 *
 * @param <S> what the check remembers per player
 */
public abstract class Check<S extends CheckState> {

    private final CheckInfo info;
    private int index = -1;
    private CheckSettings settings;

    protected Check(CheckInfo info) {
        this.info = info;
    }

    /** Creates the memory for a player who just joined. */
    public abstract S newState();

    /** Examines one client tick. */
    protected abstract void inspect(TickContext context, S state);

    /** Reads this check's own settings. Called at startup and after every reload. */
    protected void configure(CheckSettings settings) {
        // most checks need nothing beyond the common settings
    }

    /**
     * Records evidence against the player and raises a flag once there is enough.
     *
     * <p>The texts are only built when a flag is raised.
     *
     * @param amount  how much this observation is worth
     * @param reason  the exact condition that was violated, as a full sentence
     * @param details the numbers behind it
     */
    protected final void fail(TickContext context, S state, double amount, Supplier<String> reason,
                              Supplier<String> details) {
        if (state.accumulate(amount, context.now(), settings)) {
            context.flag(this, state, reason.get(), details.get());
        }
    }

    /**
     * Like {@link #fail}, for conclusions that depend on the blocks around the player.
     *
     * <p>The server changes its world before it tells the client, sometimes a full tick earlier. The evidence therefore
     * waits until such news would have been sent, and is dropped when there was any.
     */
    protected final void failUnlessBlocksChange(TickContext context, S state, double amount, Supplier<String> reason,
                                                Supplier<String> details) {
        context.suspect(this, state, amount, reason.get(), details.get());
    }

    public final CheckInfo info() {
        return info;
    }

    public final CheckSettings settings() {
        return settings;
    }

    final int index() {
        return index;
    }

    final void register(int newIndex) {
        index = newIndex;
    }

    public final void apply(CheckSettings newSettings) {
        settings = newSettings;
        configure(newSettings);
    }

    @SuppressWarnings("unchecked")
    final void run(TickContext context, CheckState state) {
        inspect(context, (S) state);
    }
}
