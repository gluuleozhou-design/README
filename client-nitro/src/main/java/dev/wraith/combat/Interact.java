package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Block interactions that are always built from the player's real line of sight.
 * <p>
 * Every hit result comes from a raycast along the current camera rotation, exactly like
 * vanilla's crosshair, so the position, face and hit vector sent to the server always match
 * what the player is looking at and are within reach. If the crosshair isn't on the target
 * the helpers return null and the caller aims first instead of sending anything.
 */
public final class Interact {
    private Interact() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    public static double reach() {
        ClientPlayerEntity p = mc().player;
        return p == null ? 4.5 : p.getBlockInteractionRange();
    }

    /** The block the crosshair is on right now (outline raycast, fluids ignored). */
    public static BlockHitResult crosshair() {
        ClientPlayerEntity p = mc().player;
        if (p == null || mc().world == null) return null;
        Vec3d eye = p.getEyePos();
        Vec3d end = eye.add(p.getRotationVector().multiply(reach()));
        BlockHitResult r = mc().world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
        return r.getType() == HitResult.Type.BLOCK ? r : null;
    }

    /** Crosshair hit if it lands on {@code pos} (and on {@code side}, when given). */
    public static BlockHitResult crosshairOn(BlockPos pos, Direction side) {
        BlockHitResult r = crosshair();
        if (r == null || !r.getBlockPos().equals(pos)) return null;
        if (side != null && r.getSide() != side) return null;
        return r;
    }

    /**
     * Switches to {@code slot} (number key) and right clicks (use key), only when vanilla's own
     * crosshair is on the block and face of {@code hit}, so vanilla's click does exactly this.
     * The result shows up later this tick, when vanilla handles the click.
     */
    public static boolean use(int slot, BlockHitResult hit) {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.interactionManager == null || hit == null) return false;
        if (InvUtil.handsBusy()) return false;
        if (!Input.aimingAt(hit.getBlockPos(), hit.getSide()) || !Input.useAccepted()) return false; // never a switch without its click
        InvUtil.select(slot);
        // the click only goes if your number key for that slot really went in (or you're on it):
        // a right click with whatever else is in your hand would place or charge the wrong thing
        if (mc.player.getInventory().selectedSlot != slot) return false;
        return Input.use();
    }

    /** Switches to {@code slot} and right clicks to use the item (throw, drink, place water...). */
    public static boolean useItem(int slot) {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.interactionManager == null) return false;
        if (InvUtil.handsBusy() || !Input.useAccepted()) return false;
        InvUtil.select(slot);
        if (mc.player.getInventory().selectedSlot != slot) return false; // never use the wrong item
        return Input.use();
    }

    /** Centre of {@code face} on the block at {@code pos}, nudged randomly inside the face when {@code jitter}. */
    public static Vec3d facePoint(BlockPos pos, Direction face, boolean jitter) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double a = jitter ? r.nextDouble(-0.22, 0.22) : 0, b = jitter ? r.nextDouble(-0.22, 0.22) : 0;
        double x = pos.getX() + 0.5 + face.getOffsetX() * 0.5;
        double y = pos.getY() + 0.5 + face.getOffsetY() * 0.5;
        double z = pos.getZ() + 0.5 + face.getOffsetZ() * 0.5;
        switch (face.getAxis()) {
            case X -> { y += a; z += b; }
            case Y -> { x += a; z += b; }
            default -> { x += a; y += b; }
        }
        return new Vec3d(x, y, z);
    }

    /** Whether a ray from the eye to {@code point} first hits {@code pos} on {@code face}, within reach. */
    public static boolean canSee(BlockPos pos, Direction face, Vec3d point) {
        ClientPlayerEntity p = mc().player;
        if (p == null || mc().world == null) return false;
        Vec3d eye = p.getEyePos();
        double dist = eye.distanceTo(point);
        if (dist > reach() - 0.05) return false;
        Vec3d end = eye.add(point.subtract(eye).normalize().multiply(dist + 0.05));
        BlockHitResult r = mc().world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
        return r.getType() == HitResult.Type.BLOCK && r.getBlockPos().equals(pos) && r.getSide() == face;
    }

    /**
     * The visible face of {@code pos} needing the smallest turn from the current view, or null.
     * {@code exclude} may be null.
     */
    public static Vec3d bestVisiblePoint(BlockPos pos, Direction exclude, boolean jitter) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return null;
        List<Vec3d> found = new ArrayList<>();
        for (Direction d : Direction.values()) {
            if (d == exclude) continue;
            Vec3d pt = facePoint(pos, d, jitter);
            if (canSee(pos, d, pt)) found.add(pt);
            else if (jitter) {
                Vec3d centre = facePoint(pos, d, false);
                if (canSee(pos, d, centre)) found.add(centre);
            }
        }
        Vec3d best = null;
        double bestTurn = Double.MAX_VALUE;
        for (Vec3d pt : found) {
            double turn = Rotator.angleTo(pt);
            if (turn < bestTurn) {
                bestTurn = turn;
                best = pt;
            }
        }
        return best;
    }
}
