package dev.aegis.anticheat.alert;

import dev.aegis.anticheat.violation.Flag;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Shows every flag to every staff member who may see alerts.
 *
 * <p>There is no filter, no cooldown and no merging. The only ways not to see a flag are lacking the
 * permission and having switched alerts off for oneself.
 */
public final class AlertManager {

    public static final String PERMISSION = "aegis.alerts";

    private final Set<UUID> muted = new HashSet<>();
    private boolean toConsole;

    public void configure(boolean alertConsole) {
        toConsole = alertConsole;
    }

    public void send(Flag flag) {
        Component message = null;
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (receives(viewer)) {
                message = message == null ? AlertFormatter.format(flag) : message;
                viewer.sendMessage(message);
            }
        }
        if (toConsole) {
            Bukkit.getConsoleSender().sendMessage(message == null ? AlertFormatter.format(flag) : message);
        }
    }

    public boolean receives(Player viewer) {
        return viewer.hasPermission(PERMISSION) && !muted.contains(viewer.getUniqueId());
    }

    /** Flips alerts for one viewer and returns whether they are now on. */
    public boolean toggle(Player viewer) {
        if (muted.remove(viewer.getUniqueId())) {
            return true;
        }
        muted.add(viewer.getUniqueId());
        return false;
    }

    /** Alerts start switched on every session, so nobody misses flags because of an old toggle. */
    public void forget(Player viewer) {
        muted.remove(viewer.getUniqueId());
    }
}
