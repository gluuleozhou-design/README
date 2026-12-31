package dev.aegis.anticheat.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class CheckStateTest {

    private static CheckSettings settings(double evidence, double decay) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("enabled", true);
        yaml.set("evidence", evidence);
        yaml.set("evidence-decay", decay);
        yaml.set("vl-decay-seconds", 30);
        return new CheckSettings(null, yaml, warning -> { });
    }

    @Test
    void flagsOnceEnoughEvidenceIsThereAndStartsOver() {
        CheckState state = new CheckState();
        CheckSettings settings = settings(3.0, 0.0);
        assertFalse(state.accumulate(1.0, 1, settings));
        assertFalse(state.accumulate(1.0, 2, settings));
        assertTrue(state.accumulate(1.0, 3, settings));
        assertFalse(state.accumulate(1.0, 4, settings));
    }

    @Test
    void evidenceFades() {
        CheckState state = new CheckState();
        CheckSettings settings = settings(2.0, 0.1);
        assertFalse(state.accumulate(1.5, 0, settings));
        assertFalse(state.accumulate(1.5, 20, settings));
    }

    @Test
    void violationLevelRisesWithFlagsAndDecaysWithTime() {
        CheckState state = new CheckState();
        assertEquals(1, state.recordViolation(0, 30));
        assertEquals(2, state.recordViolation(1_000, 30));
        assertEquals(3, state.recordViolation(2_000, 30));
        assertEquals(3, state.violations(31_000, 30));
        assertEquals(2, state.violations(32_000, 30));
        assertEquals(0, state.violations(1_000_000, 30));
        assertEquals(1, state.recordViolation(1_000_000, 30));
    }
}
