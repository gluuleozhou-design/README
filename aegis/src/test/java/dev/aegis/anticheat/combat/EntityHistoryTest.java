package dev.aegis.anticheat.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

class EntityHistoryTest {

    private static EntityHistory walking(int ticks) {
        EntityHistory history = new EntityHistory();
        for (int t = 1; t <= ticks; t++) {
            history.record(t, new BoundingBox(t, 0, 0, t + 0.6, 1.8, 0.6));
        }
        return history;
    }

    private static double[] rangeX(EntityHistory history, int from, int to) {
        double[] range = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        history.sweep(from, to, (minX, minY, minZ, maxX, maxY, maxZ) -> {
            range[0] = Math.min(range[0], minX);
            range[1] = Math.max(range[1], maxX);
        });
        return range;
    }

    @Test
    void sweepCoversExactlyTheRequestedTicks() {
        double[] range = rangeX(walking(30), 10, 14);
        assertEquals(10.0, range[0]);
        assertEquals(14.6, range[1]);
    }

    @Test
    void sweepSurvivesOverwrittenEntries() {
        double[] range = rangeX(walking(500), 490, 495);
        assertEquals(490.0, range[0]);
        assertEquals(495.6, range[1]);
    }

    @Test
    void coversOnlyWhatIsStillRecorded() {
        EntityHistory history = walking(500);
        assertTrue(history.covers(450));
        assertFalse(history.covers(400));
        assertFalse(new EntityHistory().covers(1));
    }
}
