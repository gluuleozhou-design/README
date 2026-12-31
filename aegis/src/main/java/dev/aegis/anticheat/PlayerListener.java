package dev.aegis.anticheat;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import dev.aegis.anticheat.alert.AlertManager;
import dev.aegis.anticheat.data.PlayerDataManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Connects server events to AEGIS. Only observes; no event is ever cancelled or changed. */
final class PlayerListener implements Listener {

    private final PlayerDataManager players;
    private final AlertManager alerts;

    PlayerListener(PlayerDataManager players, AlertManager alerts) {
        this.players = players;
        this.alerts = alerts;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        players.add(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        players.remove(event.getPlayer());
        alerts.forget(event.getPlayer());
    }

    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        players.endServerTick(event.getTickNumber());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        players.pistonMoved(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent event) {
        players.pistonMoved(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && event.getCaught() instanceof Player caught) {
            players.reeledIn(caught);
        }
    }
}
