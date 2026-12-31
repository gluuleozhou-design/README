package dev.aegis.anticheat.check;

import dev.aegis.anticheat.combat.AttackAnalysis;
import dev.aegis.anticheat.data.PlayerData;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.packet.ClientTick;
import java.util.List;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;

/** Holds every registered check and runs them for each client tick. */
public final class CheckManager {

    private static final double COST_SMOOTHING = 0.001;

    private final Logger logger;
    private final List<Check<?>> checks;
    private final Check<?>[] active;
    private double averageNanos;

    public CheckManager(List<Check<?>> checks, Logger logger) {
        this.logger = logger;
        this.checks = List.copyOf(checks);
        this.active = this.checks.toArray(Check<?>[]::new);
        for (int i = 0; i < active.length; i++) {
            active[i].register(i);
        }
    }

    public List<Check<?>> checks() {
        return checks;
    }

    public long enabledCount() {
        return checks.stream().filter(check -> check.settings().enabled()).count();
    }

    /** Hands every check its settings. */
    public void configure(Function<String, CheckSettings> settings) {
        for (Check<?> check : checks) {
            check.apply(settings.apply(check.info().id()));
        }
    }

    public CheckState[] newStates() {
        CheckState[] states = new CheckState[active.length];
        for (int i = 0; i < active.length; i++) {
            states[i] = active[i].newState();
        }
        return states;
    }

    public void process(PlayerData data, ClientTick tick) {
        long start = System.nanoTime();
        int serverTick = Bukkit.getCurrentTick();
        MovementSample movement = data.movement().update(tick, serverTick);
        List<AttackAnalysis> attacks = data.combat().analyse(tick, movement, data.movement(), serverTick);
        TickContext context = data.context();
        context.begin(tick, movement, attacks);
        CheckState[] states = data.states();
        for (int i = 0; i < active.length; i++) {
            Check<?> check = active[i];
            if (check.settings().enabled()) {
                try {
                    check.run(context, states[i]);
                } catch (RuntimeException e) {
                    logger.log(Level.SEVERE, "Check '" + check.info().id() + "' failed for " + data.player().getName(), e);
                }
            }
        }
        averageNanos += (System.nanoTime() - start - averageNanos) * COST_SMOOTHING;
    }

    /** Typical main-thread time spent per player per client tick, in microseconds. */
    public double averageMicros() {
        return averageNanos / 1000.0;
    }
}
