package dev.aegis.anticheat.config;

import dev.aegis.anticheat.check.CheckSettings;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/**
 * Creates and reads config.yml and checks.yml.
 *
 * <p>Both files are parsed completely before either takes effect, so a typo never leaves the server with half
 * a configuration. Settings missing from a file, for example after an update, use the bundled values.
 */
public final class ConfigManager {

    private static final String MAIN = "config.yml";
    private static final String CHECKS = "checks.yml";
    private static final Pattern LINE_NUMBER = Pattern.compile("line (\\d+)");

    private final Plugin plugin;
    private YamlConfiguration main;
    private YamlConfiguration checks;
    private YamlConfiguration bundledChecks;
    private final List<String> warnings = new ArrayList<>();

    public ConfigManager(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Loads both files, creating them first when they do not exist.
     *
     * @throws ConfigException when a file cannot be read; the previous configuration then stays in effect
     */
    public void load() throws ConfigException {
        YamlConfiguration newMain = read(MAIN);
        YamlConfiguration newChecks = read(CHECKS);
        newMain.setDefaults(bundled(MAIN));
        if (bundledChecks == null) {
            bundledChecks = bundled(CHECKS);
        }
        main = newMain;
        checks = newChecks;
        warnings.clear();
        for (String id : checks.getKeys(false)) {
            if (!bundledChecks.contains(id)) {
                warnings.add("checks.yml: there is no check called '" + id + "'.");
            }
        }
    }

    /** Values in the server's files that were ignored. Complete once every check has read its settings. */
    public List<String> warnings() {
        return warnings;
    }

    /** Uses the bundled files only. Keeps the server protected when its own files are broken at startup. */
    public void loadBundled() throws ConfigException {
        main = bundled(MAIN);
        bundledChecks = bundled(CHECKS);
        checks = bundledChecks;
        warnings.clear();
    }

    private YamlConfiguration read(String name) throws ConfigException {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) {
            plugin.saveResource(name, false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ConfigException(name + " could not be read: " + describe(e.getMessage()), e);
        }
        return yaml;
    }

    private YamlConfiguration bundled(String name) throws ConfigException {
        try (InputStream in = plugin.getResource(name)) {
            if (in == null) {
                throw new ConfigException(name + " is missing from the plugin jar", null);
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ConfigException(name + " could not be read from the plugin jar", e);
        }
    }

    /** YAML errors are long; the reason and the last line number they mention are what helps. */
    private static String describe(String message) {
        if (message == null) {
            return "unknown error";
        }
        String line = null;
        Matcher matcher = LINE_NUMBER.matcher(message);
        while (matcher.find()) {
            line = matcher.group(1);
        }
        return message.lines().findFirst().orElse("unknown error") + (line == null ? "" : " (line " + line + ")");
    }

    public boolean alertConsole() {
        return main.getBoolean("alerts.console");
    }

    public boolean logToFile() {
        return main.getBoolean("logging.file");
    }

    public CheckSettings check(String id) {
        ConfigurationSection defaults = bundledChecks.getConfigurationSection(id);
        if (defaults == null) {
            throw new IllegalStateException("Bundled checks.yml has no section '" + id + "'");
        }
        return new CheckSettings(checks.getConfigurationSection(id), defaults, warnings::add);
    }

    /** A configuration file could not be used. The message is meant for the server owner. */
    public static final class ConfigException extends Exception {
        ConfigException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
