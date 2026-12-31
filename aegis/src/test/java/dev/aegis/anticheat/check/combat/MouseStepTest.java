package dev.aegis.anticheat.check.combat;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class MouseStepTest {

    /** View changes the way the client computes them, including its float rounding. */
    private static double[] mouse(double sensitivity, double largestAngle, Random random) {
        double f = sensitivity * 0.6F + 0.2F;
        double counts = f * f * f * 8.0;
        double most = Math.max(1.0, largestAngle / (counts * 0.15));
        float pitch = 0.0F;
        double[] deltas = new double[AimStepCheck.WINDOW];
        for (int i = 0; i < deltas.length; ) {
            float next = pitch + (float) (Math.ceil(most * random.nextDouble()) * (random.nextBoolean() ? counts : -counts)) * 0.15F;
            double delta = Math.abs((double) next - pitch);
            if (delta > 0.0 && delta <= 10.0 && Math.abs(next) < 89.0F) {
                deltas[i++] = delta;
                pitch = next;
            }
        }
        return deltas;
    }

    @Test
    void realMouseInputMatchesAtEverySensitivity() {
        Random random = new Random(1);
        for (int percent = 0; percent <= 100; percent++) {
            for (double largestAngle : new double[] {0.3, 3.0, 9.0}) {
                double share = MouseStep.matchingShare(mouse(percent / 100.0, largestAngle, random));
                assertTrue(share > 0.9, "sensitivity " + percent + "%, up to " + largestAngle + " degrees: " + share);
            }
        }
    }

    @Test
    void calculatedRotationsDoNotMatch() {
        Random random = new Random(2);
        for (int run = 0; run < 200; run++) {
            double[] deltas = random.doubles(AimStepCheck.WINDOW, 0.05, 5.0).map(d -> (float) d).toArray();
            double share = MouseStep.matchingShare(deltas);
            assertTrue(share < 0.5, "share " + share);
        }
    }
}
