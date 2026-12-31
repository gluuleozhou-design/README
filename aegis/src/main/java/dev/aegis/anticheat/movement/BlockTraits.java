package dev.aegis.anticheat.movement;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;

/** Movement-relevant properties of every block type, looked up once at startup. */
final class BlockTraits {

    static final int WATER = 1;
    static final int LAVA = 1 << 1;
    static final int MAY_BE_WATERLOGGED = 1 << 2;
    static final int CLIMBABLE = 1 << 3;
    static final int STICKY = 1 << 4;
    static final int HONEY = 1 << 5;
    static final int BOUNCY = 1 << 6;
    static final int PISTON = 1 << 7;
    static final int SHULKER_BOX = 1 << 8;

    private static final int[] FLAGS;
    private static final double[] FRICTION;
    private static final double[] SPEED_FACTOR;

    static {
        Material[] materials = Material.values();
        FLAGS = new int[materials.length];
        FRICTION = new double[materials.length];
        SPEED_FACTOR = new double[materials.length];
        for (Material material : materials) {
            int i = material.ordinal();
            FRICTION[i] = Physics.DEFAULT_FRICTION;
            SPEED_FACTOR[i] = 1.0;
            if (!material.isLegacy() && material.isBlock()) {
                FRICTION[i] = material.getSlipperiness();
                FLAGS[i] = flagsOf(material);
                if (material == Material.SOUL_SAND || material == Material.HONEY_BLOCK) {
                    SPEED_FACTOR[i] = 0.4F;
                }
            }
        }
    }

    private BlockTraits() {
    }

    private static int flagsOf(Material material) {
        int flags = switch (material) {
            case WATER, BUBBLE_COLUMN, KELP, KELP_PLANT, SEAGRASS, TALL_SEAGRASS -> WATER;
            case LAVA -> LAVA;
            case COBWEB, POWDER_SNOW, SWEET_BERRY_BUSH -> STICKY;
            case HONEY_BLOCK -> HONEY;
            case SLIME_BLOCK -> BOUNCY;
            case MOVING_PISTON -> PISTON;
            default -> 0;
        };
        if (Tag.CLIMBABLE.isTagged(material) || Tag.TRAPDOORS.isTagged(material)) {
            flags |= CLIMBABLE; // an open trapdoor above a ladder can be climbed
        }
        if (Tag.SHULKER_BOXES.isTagged(material)) {
            flags |= SHULKER_BOX;
        }
        if (Tag.BEDS.isTagged(material)) {
            flags |= BOUNCY;
        }
        BlockData data = material.createBlockData();
        if (data instanceof Waterlogged) {
            flags |= MAY_BE_WATERLOGGED;
        }
        return flags;
    }

    static int flags(Material material) {
        return FLAGS[material.ordinal()];
    }

    static double friction(Material material) {
        return FRICTION[material.ordinal()];
    }

    static double speedFactor(Material material) {
        return SPEED_FACTOR[material.ordinal()];
    }
}
