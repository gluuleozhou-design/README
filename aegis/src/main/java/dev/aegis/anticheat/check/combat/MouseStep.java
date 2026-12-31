package dev.aegis.anticheat.check.combat;

/** Recognises whether view changes are multiples of one mouse step. */
final class MouseStep {

    /** Just below the step of the lowest sensitivity setting, which is 0.2 cubed, times 8, times 0.15 = 0.0096. */
    private static final double SMALLEST_STEP = 0.009;
    /** Rounding left in differences of angles that are sent as floats. */
    private static final double ROUNDING = 0.0012;

    private MouseStep() {
    }

    /** Share of neighbouring changes that have a plausible step in common, from 0 to 1. */
    static double matchingShare(double[] deltas) {
        int matches = 0;
        for (int i = 1; i < deltas.length; i++) {
            if (commonStep(deltas[i - 1], deltas[i]) >= SMALLEST_STEP) {
                matches++;
            }
        }
        return matches / (double) (deltas.length - 1);
    }

    /** Greatest common divisor of two decimals, or 0 when nothing above rounding noise is left. */
    static double commonStep(double a, double b) {
        double larger = Math.max(a, b);
        double smaller = Math.min(a, b);
        while (smaller > ROUNDING) {
            double rest = larger % smaller;
            if (smaller - rest < ROUNDING) {
                rest = 0.0; // just below a full multiple
            }
            larger = smaller;
            smaller = rest;
        }
        return larger;
    }
}
