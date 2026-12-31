package dev.aegis.anticheat.check;

import dev.aegis.anticheat.combat.AttackAnalysis;
import dev.aegis.anticheat.data.PlayerData;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.movement.MovementTracker;
import dev.aegis.anticheat.packet.ClientTick;
import dev.aegis.anticheat.violation.ViolationManager;
import java.util.ArrayDeque;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Everything a check may look at for one client tick. One instance per player, refilled every tick. */
public final class TickContext {

    /** A block changed during one server tick is announced during the next one at the latest. */
    private static final int BLOCK_NEWS_TICKS = 2;

    private final PlayerData data;
    private final ViolationManager violations;
    private ClientTick tick;
    private MovementSample movement;
    private List<AttackAnalysis> attacks = List.of();
    private final ArrayDeque<Suspicion> suspicions = new ArrayDeque<>();

    public TickContext(PlayerData data, ViolationManager violations) {
        this.data = data;
        this.violations = violations;
    }

    /** Evidence that only counts if the blocks around the player turn out to be unchanged. */
    private record Suspicion(Check<?> check, CheckState state, double amount, String reason, String details,
                             String circumstances, int clientTick, int serverTick, int blockChanges) {
    }

    public void begin(ClientTick newTick, MovementSample newMovement, List<AttackAnalysis> newAttacks) {
        tick = newTick;
        movement = newMovement;
        attacks = newAttacks;
        settleSuspicions();
    }

    void flag(Check<?> check, CheckState state, String reason, String details) {
        violations.flag(data, check, state, reason, details, tracker().describeContext());
    }

    void suspect(Check<?> check, CheckState state, double amount, String reason, String details) {
        suspicions.add(new Suspicion(check, state, amount, reason, details, tracker().describeContext(), now(),
            Bukkit.getCurrentTick(), data.monitor().nearbyBlockChanges()));
    }

    private void settleSuspicions() {
        while (!suspicions.isEmpty() && Bukkit.getCurrentTick() - suspicions.peek().serverTick() >= BLOCK_NEWS_TICKS) {
            Suspicion s = suspicions.poll();
            if (s.blockChanges() == data.monitor().nearbyBlockChanges()
                && s.state().accumulate(s.amount(), s.clientTick(), s.check().settings())) {
                violations.flag(data, s.check(), s.state(), s.reason(), s.details(), s.circumstances());
            }
        }
    }

    public Player player() {
        return data.player();
    }

    /** What the client sent during this tick. */
    public ClientTick tick() {
        return tick;
    }

    /** This tick's movement, or null when it cannot be judged. */
    public MovementSample movement() {
        return movement;
    }

    /** Movement state that outlives a single tick. */
    public MovementTracker tracker() {
        return data.movement();
    }

    /** This tick's attacks on targets whose past positions are known well enough to judge. */
    public List<AttackAnalysis> attacks() {
        return attacks;
    }

    /** The current client tick number. */
    public int now() {
        return data.movement().tick();
    }
}
