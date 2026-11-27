package dev.wraith.combat;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Works out how to put a block into a given cell by clicking a face you can actually see:
 * which neighbour to click, which face, and the point to aim at. Never clicks containers,
 * crafting stations or anchors (that would open a screen or use the anchor instead).
 */
public final class Placements {
    private Placements() {}

    /** How to place into {@code cell}: click {@code support} on {@code face} at {@code aim}, or in mid-air when support is null. */
    public record Plan(BlockPos cell, BlockPos support, Direction face, Vec3d aim) {
        public boolean air() { return support == null; }

        /** The crosshair hit for this plan right now, or null if the aim isn't there yet. */
        public BlockHitResult hit() {
            return Interact.crosshairOn(support, face);
        }
    }

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    public static boolean free(BlockPos cell, Block block) {
        ClientWorld w = mc().world;
        return w.getBlockState(cell).isReplaceable() && w.canPlace(block.getDefaultState(), cell, ShapeContext.absent());
    }

    private static boolean clickable(BlockPos pos, Direction face) {
        ClientWorld w = mc().world;
        BlockState s = w.getBlockState(pos);
        if (s.isReplaceable() || s.isOf(Blocks.RESPAWN_ANCHOR) || s.hasBlockEntity()) return false;
        if (s.createScreenHandlerFactory(w, pos) != null) return false;
        return s.isSideSolidFullSquare(w, pos, face);
    }

    /**
     * Best plan for {@code cell} (smallest camera turn), skipping {@code avoid} as a support,
     * or null. Mid-air placement isn't something vanilla does, so it's never used ({@code allowAir} is ignored).
     */
    public static Plan plan(BlockPos cell, Block block, BlockPos avoid, boolean allowAir, boolean jitter) {
        ClientPlayerEntity p = mc().player;
        if (p == null || !free(cell, block)) return null;
        double reach = Interact.reach() - 0.2;
        Plan best = null;
        double bestTurn = Double.MAX_VALUE;
        for (Direction n : Direction.values()) {
            BlockPos support = cell.offset(n);
            if (support.equals(avoid)) continue;
            Direction face = n.getOpposite();
            if (!clickable(support, face)) continue;
            Vec3d pt = Interact.facePoint(support, face, jitter);
            if (!Interact.canSee(support, face, pt) || p.getEyePos().distanceTo(pt) > reach) {
                pt = Interact.facePoint(support, face, false);
                if (!Interact.canSee(support, face, pt) || p.getEyePos().distanceTo(pt) > reach) continue;
            }
            double turn = Rotator.angleTo(pt) + (n == Direction.DOWN ? 0 : 12); // prefer standing it on the ground
            if (turn < bestTurn) {
                bestTurn = turn;
                best = new Plan(cell, support, face, pt);
            }
        }
        return best;
    }
}
