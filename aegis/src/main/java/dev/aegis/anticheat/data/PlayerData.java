package dev.aegis.anticheat.data;

import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import dev.aegis.anticheat.combat.CombatTracker;
import dev.aegis.anticheat.combat.EntityHistory;
import dev.aegis.anticheat.movement.MovementTracker;
import dev.aegis.anticheat.packet.PacketMonitor;
import dev.aegis.anticheat.violation.Flag;
import dev.aegis.anticheat.violation.ViolationManager;
import java.util.ArrayDeque;
import java.util.List;
import org.bukkit.entity.Player;

/** Everything AEGIS knows about one online player. Dropped as a whole when they leave. */
public final class PlayerData {

    private static final int REMEMBERED_FLAGS = 10;

    private final Player player;
    private final MovementTracker movement;
    private final CombatTracker combat;
    private final EntityHistory history = new EntityHistory();
    private final CheckState[] states;
    private final TickContext context;
    private final ArrayDeque<Flag> recentFlags = new ArrayDeque<>(REMEMBERED_FLAGS);
    private PacketMonitor monitor;

    PlayerData(Player player, CheckState[] states, CombatTracker combat, MovementTracker movement,
               ViolationManager violations) {
        this.player = player;
        this.states = states;
        this.movement = movement;
        this.combat = combat;
        this.context = new TickContext(this, violations);
    }

    public Player player() {
        return player;
    }

    public MovementTracker movement() {
        return movement;
    }

    public CombatTracker combat() {
        return combat;
    }

    /** Where this player's hitbox was on recent server ticks, for judging attacks against them. */
    public EntityHistory history() {
        return history;
    }

    public CheckState[] states() {
        return states;
    }

    public TickContext context() {
        return context;
    }

    public PacketMonitor monitor() {
        return monitor;
    }

    void monitor(PacketMonitor newMonitor) {
        monitor = newMonitor;
    }

    public void remember(Flag flag) {
        if (recentFlags.size() == REMEMBERED_FLAGS) {
            recentFlags.removeLast();
        }
        recentFlags.addFirst(flag);
    }

    /** The latest flags, newest first. */
    public List<Flag> recentFlags() {
        return List.copyOf(recentFlags);
    }
}
