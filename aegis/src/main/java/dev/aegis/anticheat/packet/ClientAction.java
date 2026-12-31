package dev.aegis.anticheat.packet;

/**
 * Something the client did during a tick, other than moving.
 *
 * <p>Actions keep the order they were sent in. {@link #afterMovement()} is true when the action
 * arrived after that tick's movement packet, which a vanilla client never does.
 */
public sealed interface ClientAction {

    boolean afterMovement();

    record Attack(int entityId, boolean afterMovement) implements ClientAction {
    }

    record Swing(boolean afterMovement) implements ClientAction {
    }

    record Dig(DigType type, int x, int y, int z, boolean afterMovement) implements ClientAction {
    }

    /** A right-click on a block. Hit coordinates are absolute world coordinates. */
    record UseOnBlock(int x, int y, int z, BlockFaceNormal face, double hitX, double hitY, double hitZ,
                      boolean inside, boolean afterMovement) implements ClientAction {
    }

    record UseItem(boolean afterMovement) implements ClientAction {
    }

    record InventoryClick(int containerId, int slot, boolean afterMovement) implements ClientAction {
    }

    record SelectSlot(int slot, boolean afterMovement) implements ClientAction {
    }

    record Command(CommandType type, boolean afterMovement) implements ClientAction {
    }

    enum DigType {
        START_DESTROY_BLOCK, ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK, OTHER
    }

    enum CommandType {
        PRESS_SHIFT_KEY, RELEASE_SHIFT_KEY, START_SPRINTING, STOP_SPRINTING, OTHER
    }

    /** Block faces in Minecraft's own ordinal order, with their outward normals. */
    enum BlockFaceNormal {
        DOWN(0, -1, 0), UP(0, 1, 0), NORTH(0, 0, -1), SOUTH(0, 0, 1), WEST(-1, 0, 0), EAST(1, 0, 0);

        private static final BlockFaceNormal[] VALUES = values();

        public final int x;
        public final int y;
        public final int z;

        BlockFaceNormal(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        static BlockFaceNormal byOrdinal(int ordinal) {
            return VALUES[ordinal];
        }
    }
}
