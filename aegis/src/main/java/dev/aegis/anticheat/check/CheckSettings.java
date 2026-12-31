package dev.aegis.anticheat.check;

import java.util.function.Consumer;
import org.bukkit.configuration.ConfigurationSection;

/** One check's section of checks.yml. Values missing from the server's file come from the bundled one. */
public final class CheckSettings {

    private final ConfigurationSection section;
    private final ConfigurationSection defaults;
    private final Consumer<String> warnings;
    private final boolean enabled;
    private final double evidence;
    private final double evidenceDecay;
    private final int violationDecaySeconds;

    /**
     * @param section the server's settings, or null when its file has none for this check
     * @param warnings told about values that cannot be used
     */
    public CheckSettings(ConfigurationSection section, ConfigurationSection defaults, Consumer<String> warnings) {
        this.section = section;
        this.defaults = defaults;
        this.warnings = warnings;
        this.enabled = readEnabled();
        this.evidence = number("evidence");
        this.evidenceDecay = number("evidence-decay");
        this.violationDecaySeconds = Math.max(1, (int) number("vl-decay-seconds"));
    }

    private boolean readEnabled() {
        boolean fallback = defaults.getBoolean("enabled");
        if (section == null || !section.isSet("enabled")) {
            return fallback;
        }
        if (!section.isBoolean("enabled")) {
            reject("enabled", "true or false", fallback);
            return fallback;
        }
        return section.getBoolean("enabled");
    }

    private void reject(String key, String expected, Object fallback) {
        warnings.accept("checks.yml: " + defaults.getName() + "." + key + " is '" + section.get(key) + "' but must be "
            + expected + ". Using " + fallback + ".");
    }

    public boolean enabled() {
        return enabled;
    }

    /** Evidence needed for one flag. */
    public double evidence() {
        return evidence;
    }

    /** Evidence forgotten per client tick. */
    public double evidenceDecay() {
        return evidenceDecay;
    }

    /** Seconds without a flag after which the violation level drops by one. */
    public int violationDecaySeconds() {
        return violationDecaySeconds;
    }

    /** A numeric setting. Every key a check asks for must exist in the bundled checks.yml. */
    public double number(String key) {
        if (!defaults.isDouble(key) && !defaults.isInt(key)) {
            throw new IllegalStateException("Bundled checks.yml has no number '" + defaults.getName() + "." + key + "'");
        }
        double fallback = defaults.getDouble(key);
        if (section == null || !section.isSet(key)) {
            return fallback;
        }
        double value = section.getDouble(key, Double.NaN);
        if (!Double.isFinite(value) || value < 0.0) {
            reject(key, "a number of 0 or more", fallback);
            return fallback;
        }
        return value;
    }
}
