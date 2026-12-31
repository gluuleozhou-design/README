package dev.aegis.anticheat;

import dev.aegis.anticheat.alert.AlertManager;
import dev.aegis.anticheat.alert.Theme;
import dev.aegis.anticheat.check.CheckManager;
import dev.aegis.anticheat.check.Checks;
import dev.aegis.anticheat.command.AegisCommand;
import dev.aegis.anticheat.config.ConfigManager;
import dev.aegis.anticheat.config.ConfigManager.ConfigException;
import dev.aegis.anticheat.data.PlayerDataManager;
import dev.aegis.anticheat.log.FlagLogger;
import dev.aegis.anticheat.packet.NmsBridge;
import dev.aegis.anticheat.violation.ViolationManager;
import java.util.Objects;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Starts AEGIS, wires its parts together and takes them down again. */
public final class AegisPlugin extends JavaPlugin {

    private ConfigManager config;
    private AlertManager alerts;
    private FlagLogger flagLogger;
    private ViolationManager violations;
    private CheckManager checks;
    private PlayerDataManager players;

    @Override
    public void onEnable() {
        announce("Initializing AEGIS AntiCheat...");
        try {
            NmsBridge.verify();
        } catch (LinkageError e) {
            getLogger().log(Level.SEVERE, "This server (" + Bukkit.getMinecraftVersion() + ") is not supported. "
                + "AEGIS needs Paper 1.21.4 and will stay disabled.", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        config = new ConfigManager(this);
        alerts = new AlertManager();
        flagLogger = new FlagLogger(getDataPath().resolve("logs"), getLogger());
        violations = new ViolationManager(alerts, flagLogger);
        checks = new CheckManager(Checks.create(), getLogger());
        players = new PlayerDataManager(checks, violations, getLogger());
        try {
            loadConfiguration();
        } catch (ConfigException e) {
            getLogger().severe(e.getMessage());
            getLogger().severe("Using the built-in settings until the file is fixed and /aegis reload is run.");
            try {
                config.loadBundled();
            } catch (ConfigException broken) {
                throw new IllegalStateException("The plugin jar is damaged", broken);
            }
            applyConfiguration();
        }
        flagLogger.start();
        announce("Registered " + checks.checks().size() + " detection checks.");

        Bukkit.getPluginManager().registerEvents(new PlayerListener(players, alerts), this);
        announce("Movement engine initialized.");
        announce("Combat engine initialized.");

        for (Player player : Bukkit.getOnlinePlayers()) {
            players.add(player); // after a plugin reload
        }
        announce("Packet monitoring initialized.");

        PluginCommand command = Objects.requireNonNull(getCommand("aegis"), "plugin.yml does not declare /aegis");
        AegisCommand executor = new AegisCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        announce("All systems operational.");
    }

    @Override
    public void onDisable() {
        if (players != null) {
            players.removeAll();
        }
        if (flagLogger != null) {
            flagLogger.close();
        }
    }

    private void announce(String message) {
        // Paper adds the "[AEGIS]" tag to everything this logger prints.
        getComponentLogger().info(Component.text(message, Theme.HIGHLIGHT));
    }

    private void loadConfiguration() throws ConfigException {
        config.load();
        applyConfiguration();
    }

    private void applyConfiguration() {
        alerts.configure(config.alertConsole());
        flagLogger.configure(config.logToFile());
        checks.configure(config::check);
        config.warnings().forEach(getLogger()::warning);
    }

    /**
     * Reads the configuration files again.
     *
     * @return what is wrong with them, or null when they were applied
     */
    public String reloadConfiguration() {
        try {
            loadConfiguration();
            return null;
        } catch (ConfigException e) {
            return e.getMessage();
        }
    }

    public ConfigManager configuration() {
        return config;
    }

    public AlertManager alerts() {
        return alerts;
    }

    public ViolationManager violations() {
        return violations;
    }

    public CheckManager checks() {
        return checks;
    }

    public PlayerDataManager players() {
        return players;
    }
}
