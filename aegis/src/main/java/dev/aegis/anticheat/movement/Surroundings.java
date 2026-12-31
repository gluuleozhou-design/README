package dev.aegis.anticheat.movement;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.Waterlogged;

/** The blocks touching a player at one position. Reused between ticks to avoid allocation. */
public final class Surroundings {

    /** Reach slightly past the hitbox, so contact is noticed a little early rather than late. */
    private static final double MARGIN = 0.1;
    private static final double GROUND_OFFSET = 0.500001;

    private int flags;
    private double minFriction;
    private double maxFriction;
    private double minSpeedFactor;
    private double maxSpeedFactor;
    private Material ground = Material.AIR;
    private boolean loaded;

    void scan(World world, double x, double y, double z, double width, double height) {
        flags = 0;
        minFriction = Double.MAX_VALUE;
        maxFriction = 0.0;
        minSpeedFactor = 1.0;
        maxSpeedFactor = 0.0;
        double half = width / 2.0;

        int minX = floor(x - half - MARGIN);
        int maxX = floor(x + half + MARGIN);
        int minZ = floor(z - half - MARGIN);
        int maxZ = floor(z + half + MARGIN);
        loaded = isLoaded(world, minX, minZ) && isLoaded(world, maxX, maxZ)
            && isLoaded(world, minX, maxZ) && isLoaded(world, maxX, minZ);
        if (!loaded) {
            return;
        }

        int groundY = floor(y - GROUND_OFFSET);
        int feetY = floor(y);
        int minY = Math.min(groundY, floor(y - MARGIN));
        int maxY = floor(y + height + MARGIN);
        int footMinX = floor(x - half - 1.0E-3);
        int footMaxX = floor(x + half + 1.0E-3);
        int footMinZ = floor(z - half - 1.0E-3);
        int footMaxZ = floor(z + half + 1.0E-3);
        int centreX = floor(x);
        int centreZ = floor(z);

        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                boolean underFoot = bx >= footMinX && bx <= footMaxX && bz >= footMinZ && bz <= footMaxZ;
                double columnFactor = 1.0;
                for (int by = minY; by <= maxY; by++) {
                    Material type = world.getType(bx, by, bz);
                    if (by == groundY && underFoot) {
                        double friction = BlockTraits.friction(type);
                        minFriction = Math.min(minFriction, friction);
                        maxFriction = Math.max(maxFriction, friction);
                        if (bx == centreX && bz == centreZ) {
                            ground = type;
                        }
                    }
                    if (underFoot && (by == groundY || by == feetY)) {
                        columnFactor = Math.min(columnFactor, BlockTraits.speedFactor(type));
                    }
                    int traits = type.isAir() ? 0 : BlockTraits.flags(type);
                    if ((traits & BlockTraits.MAY_BE_WATERLOGGED) != 0
                        && world.getBlockData(bx, by, bz) instanceof Waterlogged waterlogged && waterlogged.isWaterlogged()) {
                        traits |= BlockTraits.WATER;
                    }
                    flags |= traits;
                }
                if (underFoot) {
                    minSpeedFactor = Math.min(minSpeedFactor, columnFactor);
                    maxSpeedFactor = Math.max(maxSpeedFactor, columnFactor);
                }
            }
        }
    }

    private static boolean isLoaded(World world, int x, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4);
    }

    static int floor(double value) {
        return (int) Math.floor(value);
    }

    private boolean has(int trait) {
        return (flags & trait) != 0;
    }

    public boolean fluid() {
        return has(BlockTraits.WATER | BlockTraits.LAVA);
    }

    public boolean climbable() {
        return has(BlockTraits.CLIMBABLE);
    }

    public boolean sticky() {
        return has(BlockTraits.STICKY);
    }

    public boolean honey() {
        return has(BlockTraits.HONEY);
    }

    public boolean bouncy() {
        return has(BlockTraits.BOUNCY);
    }

    public boolean piston() {
        return has(BlockTraits.PISTON);
    }

    public boolean shulkerBox() {
        return has(BlockTraits.SHULKER_BOX);
    }

    public boolean loaded() {
        return loaded;
    }

    public double minFriction() {
        return minFriction;
    }

    public double maxFriction() {
        return maxFriction;
    }

    public double maxSpeedFactor() {
        return maxSpeedFactor;
    }

    /** True when every block under the player behaves the same, so velocity can be predicted exactly. */
    public boolean uniform() {
        return minFriction == maxFriction && minSpeedFactor == maxSpeedFactor;
    }

    public Material ground() {
        return ground;
    }
}
