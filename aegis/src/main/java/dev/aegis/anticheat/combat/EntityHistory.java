package dev.aegis.anticheat.combat;

import org.bukkit.util.BoundingBox;

/** An entity's hitbox on its most recent server ticks. */
public final class EntityHistory {

    private static final int SIZE = 64;

    private final int[] ticks = new int[SIZE];
    private final double[] boxes = new double[SIZE * 6];
    private int recorded;

    public void record(int serverTick, BoundingBox box) {
        int slot = recorded % SIZE;
        ticks[slot] = serverTick;
        int i = slot * 6;
        boxes[i] = box.getMinX();
        boxes[i + 1] = box.getMinY();
        boxes[i + 2] = box.getMinZ();
        boxes[i + 3] = box.getMaxX();
        boxes[i + 4] = box.getMaxY();
        boxes[i + 5] = box.getMaxZ();
        recorded++;
    }

    /** Whether the hitbox is known from {@code serverTick} on. */
    public boolean covers(int serverTick) {
        return recorded > 0 && ticks[recorded <= SIZE ? 0 : recorded % SIZE] <= serverTick;
    }

    /**
     * Visits the space the entity swept through between each pair of ticks in the range.
     *
     * <p>The client glides entities from one received position to the next, so it can show one anywhere
     * along the way. The box around both ends contains every such place.
     */
    public void sweep(int fromTick, int toTick, BoxVisitor visitor) {
        int available = Math.min(recorded, SIZE);
        int next = -1;
        for (int age = 0; age < available; age++) {
            int slot = Math.floorMod(recorded - 1 - age, SIZE);
            if (ticks[slot] < fromTick) {
                break;
            }
            if (ticks[slot] <= toTick || age == available - 1) {
                int a = slot * 6;
                int b = next < 0 ? a : next * 6;
                visitor.visit(Math.min(boxes[a], boxes[b]), Math.min(boxes[a + 1], boxes[b + 1]),
                    Math.min(boxes[a + 2], boxes[b + 2]), Math.max(boxes[a + 3], boxes[b + 3]),
                    Math.max(boxes[a + 4], boxes[b + 4]), Math.max(boxes[a + 5], boxes[b + 5]));
                next = slot;
            }
        }
    }

    @FunctionalInterface
    public interface BoxVisitor {
        void visit(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
    }
}
