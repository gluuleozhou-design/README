package dev.aegis.anticheat.violation;

import dev.aegis.anticheat.alert.AlertManager;
import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.data.PlayerData;
import dev.aegis.anticheat.log.FlagLogger;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Turns detections into flags: raises the violation level, alerts staff and writes the log.
 *
 * <p>It deliberately does nothing else. This version never kicks, bans, cancels or sets anyone back.
 */
public final class ViolationManager {

    private final AlertManager alerts;
    private final FlagLogger logger;
    private long totalFlags;

    public ViolationManager(AlertManager alerts, FlagLogger logger) {
        this.alerts = alerts;
        this.logger = logger;
    }

    public void flag(PlayerData data, Check<?> check, CheckState state, String reason, String details,
                     String circumstances) {
        Player player = data.player();
        long now = System.currentTimeMillis();
        int level = state.recordViolation(now, check.settings().violationDecaySeconds());
        Flag flag = new Flag(now, player.getUniqueId(), player.getName(), check.info(), reason, details,
            circumstances,
            String.format(Locale.ROOT, "%s %.2f %.2f %.2f", player.getWorld().getName(), player.getX(), player.getY(), player.getZ()),
            level, player.getPing(), Math.min(20.0, Bukkit.getTPS()[0]));
        totalFlags++;
        data.remember(flag);
        alerts.send(flag);
        logger.log(flag);
    }

    public long totalFlags() {
        return totalFlags;
    }
}
