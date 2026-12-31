package dev.aegis.anticheat.check.combat;

/** A fixed-size window of the gaps between attacks, in client ticks. */
final class Intervals {

    private final int[] values;
    private int count;

    Intervals(int size) {
        values = new int[size];
    }

    /** Adds a gap and says whether the window is now full. */
    boolean add(int ticks) {
        values[count++] = ticks;
        return count == values.length;
    }

    void clear() {
        count = 0;
    }

    int size() {
        return values.length;
    }

    double mean() {
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            sum += values[i];
        }
        return count == 0 ? 0.0 : sum / count;
    }

    double deviation() {
        double mean = mean();
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            sum += (values[i] - mean) * (values[i] - mean);
        }
        return count == 0 ? 0.0 : Math.sqrt(sum / count);
    }
}
