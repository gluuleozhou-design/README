package dev.aegis.anticheat.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class CheckSettingsTest {

    private static final String DEFAULTS =
        "fly: {enabled: true, evidence: 1.0, evidence-decay: 0.1, vl-decay-seconds: 30, tolerance: 0.5}";

    private final List<String> warnings = new ArrayList<>();

    private CheckSettings settings(String server) throws InvalidConfigurationException {
        YamlConfiguration defaults = new YamlConfiguration();
        defaults.loadFromString(DEFAULTS);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(server);
        return new CheckSettings(yaml.getConfigurationSection("fly"), defaults.getConfigurationSection("fly"), warnings::add);
    }

    @Test
    void usesTheServersValues() throws Exception {
        CheckSettings settings = settings("fly: {enabled: false, tolerance: 2}");
        assertFalse(settings.enabled());
        assertEquals(2.0, settings.number("tolerance"));
        assertEquals(1.0, settings.evidence());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void missingSectionMeansDefaultsWithoutWarning() throws Exception {
        CheckSettings settings = settings("{}");
        assertTrue(settings.enabled());
        assertEquals(0.5, settings.number("tolerance"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    void unusableValuesAreReportedAndReplaced() throws Exception {
        CheckSettings settings = settings("fly: {enabled: maybe, evidence: -3, tolerance: banana}");
        assertTrue(settings.enabled());
        assertEquals(1.0, settings.evidence());
        assertEquals(0.5, settings.number("tolerance"));
        assertEquals(List.of(
            "checks.yml: fly.enabled is 'maybe' but must be true or false. Using true.",
            "checks.yml: fly.evidence is '-3' but must be a number of 0 or more. Using 1.0.",
            "checks.yml: fly.tolerance is 'banana' but must be a number of 0 or more. Using 0.5."), warnings);
    }
}
