package dev.aegis.anticheat.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** The bundled checks.yml and the registered checks must describe the same set. */
class ChecksConfigTest {

    @Test
    void everyCheckIsConfiguredAndEverySectionHasACheck() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new InputStreamReader(
            ChecksConfigTest.class.getResourceAsStream("/checks.yml"), StandardCharsets.UTF_8));
        Set<String> ids = new HashSet<>();
        for (Check<?> check : Checks.create()) {
            String id = check.info().id();
            assertNotNull(yaml.getConfigurationSection(id), "checks.yml has no section for " + id);
            check.apply(new CheckSettings(null, yaml.getConfigurationSection(id), warning -> { })); // throws when a setting is missing
            assertNotNull(check.newState());
            ids.add(id);
        }
        assertEquals(yaml.getKeys(false), ids);
    }
}
