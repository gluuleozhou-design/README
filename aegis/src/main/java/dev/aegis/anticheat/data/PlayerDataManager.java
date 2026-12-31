package dev.aegis.anticheat.data;

import dev.aegis.anticheat.check.CheckManager;
import dev.aegis.anticheat.combat.CombatTracker;
import dev.aegis.anticheat.combat.EntityHistory;
import dev.aegis.anticheat.combat.TargetRegistry;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementTracker;
import dev.aegis.anticheat.packet.ClientTick;
import dev.aegis.anticheat.packet.PacketMonitor;
import dev.aegis.anticheat.violation.ViolationManager;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Creates player data on join, removes every trace of it on quit, and drives the per-tick bookkeeping. */
public final class PlayerDataManager {

    /** A piston moves entities for up to 3 ticks after its event, plus one to be certain. */
    private static final int PISTON_TICKS = 4;
    /** A piston pushes a row of up to 12 blocks, any of which can move a player. */
    private static final double PISTON_RADIUS_SQUARED = 15.0 * 15.0;

    private final CheckManager checks;
    private final ViolationManager violations;
    private final Logger logger;
    private final TargetRegistry targets = new TargetRegistry();
    private final Map<UUID, PlayerData> players = new HashMap<>();
    private final Map<Integer, PlayerData> byEntityId = new HashMap<>();

    public PlayerDataManager(CheckManager checks, ViolationManager violations, Logger logger) {
        this.checks = checks;
        this.violations = violations;
        this.logger = logger;
    }

    public void add(Player player) {
        remove(player);
        PlayerData data = new PlayerData(player, checks.newStates(),
            new CombatTracker(player, targets, this::historyOf), new MovementTracker(player), violations);
        try {
            data.monitor(PacketMonitor.attach(player, tick -> process(data, tick), logger));
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "Could not start monitoring " + player.getName(), e);
            return;
        }
        players.put(player.getUniqueId(), data);
        byEntityId.put(player.getEntityId(), data);
    }

    public void remove(Player player) {
        PlayerData data = players.remove(player.getUniqueId());
        if (data != null) {
            byEntityId.values().remove(data);
            data.monitor().detach();
        }
    }

    public void removeAll() {
        for (PlayerData data : players.values()) {
            data.monitor().detach();
        }
        players.clear();
        byEntityId.clear();
        targets.clear();
    }

    public PlayerData get(Player player) {
        return players.get(player.getUniqueId());
    }

    public Collection<PlayerData> all() {
        return players.values();
    }

    private EntityHistory historyOf(int entityId) {
        PlayerData data = byEntityId.get(entityId);
        return data == null ? null : data.history();
    }

    private void process(PlayerData data, ClientTick tick) {
        // A tick can still be queued when its player has already left or reconnected.
        if (players.get(data.player().getUniqueId()) == data) {
            checks.process(data, tick);
        }
    }

    /** Runs at the end of every server tick: remembers positions and closes each player's epoch. */
    public void endServerTick(int serverTick) {
        for (PlayerData data : players.values()) {
            data.history().record(serverTick, data.player().getBoundingBox());
            data.monitor().endServerTick(serverTick);
        }
        targets.recordAll(serverTick);
    }

    /** Pistons move nearby players on the client without telling the server. */
    public void pistonMoved(Block piston) {
        for (PlayerData data : players.values()) {
            Player player = data.player();
            if (player.getWorld().equals(piston.getWorld())) {
                double dx = player.getX() - piston.getX() - 0.5;
                double dy = player.getY() - piston.getY() - 0.5;
                double dz = player.getZ() - piston.getZ() - 0.5;
                if (dx * dx + dy * dy + dz * dz <= PISTON_RADIUS_SQUARED) {
                    data.movement().hold(MovementContext.PISTON, Bukkit.getCurrentTick() + PISTON_TICKS);
                }
            }
        }
    }

    /** Being reeled in by a fishing rod is applied by the pulled client itself. */
    public void reeledIn(Player player) {
        PlayerData data = get(player);
        if (data != null) {
            data.movement().hold(MovementContext.FISHING_ROD, Bukkit.getCurrentTick() + 2);
        }
    }
}
