package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.Optional;

/**
 * Lands ender pearls where you want them. Simulates the pearl tick by tick the way the game does
 * (thrown from 0.1 below your eyes at 1.5 blocks/tick plus your last move as the server knows it,
 * gravity 0.03 and drag 0.99 before each move, stopped by the first block or the target it
 * touches) and searches the throw angle whose landing spot is closest to the destination,
 * preferring the flatter, faster throw.
 */
public final class PearlAim {
    private PearlAim() {}

    /** A throw: where to look, where it lands, and how many ticks it flies. */
    public record Throw(float yaw, float pitch, Vec3d landing, int ticks, double error) {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    /** Landing point of a pearl thrown at {@code pitch}/{@code yaw}, or null if it flies off for too long. */
    public static Vec3d simulate(ClientPlayerEntity p, float yaw, float pitch, Entity stopAt, int[] ticksOut) {
        return simulate(p, yaw, pitch, stopAt, ticksOut, Double.MAX_VALUE);
    }

    /** @param maxH stop once the pearl is this far (horizontally) from you: it has overshot */
    public static Vec3d simulate(ClientPlayerEntity p, float yaw, float pitch, Entity stopAt, int[] ticksOut, double maxH) {
        float yr = yaw * MathHelper.RADIANS_PER_DEGREE, pr = pitch * MathHelper.RADIANS_PER_DEGREE;
        Vec3d v = new Vec3d(-MathHelper.sin(yr) * MathHelper.cos(pr), -MathHelper.sin(pr), MathHelper.cos(yr) * MathHelper.cos(pr)).multiply(1.5);
        // the server adds your movement as it last heard it (your last tick's move, from your last
        // position packet; the throw goes out before this tick's), the vertical part only off the ground
        Vec3d own = p.getPos().subtract(p.prevX, p.prevY, p.prevZ);
        v = v.add(own.x, p.isOnGround() ? 0 : own.y, own.z);
        Vec3d pos = new Vec3d(p.getX(), p.getEyeY() - 0.1, p.getZ());
        Box stop = stopAt == null ? null : stopAt.getBoundingBox().expand(0.3);
        int bottom = mc().world.getBottomY();
        for (int t = 1; t <= 120; t++) {
            v = new Vec3d(v.x, v.y - 0.03, v.z).multiply(0.99);   // gravity and drag, then the move
            Vec3d next = pos.add(v);
            BlockHitResult r = mc().world.raycast(new RaycastContext(pos, next, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            Vec3d end = r.getType() == HitResult.Type.BLOCK ? r.getPos() : null;
            if (stop != null) {
                Optional<Vec3d> e = stop.raycast(pos, next);
                if (e.isPresent() && (end == null || pos.squaredDistanceTo(e.get()) < pos.squaredDistanceTo(end))) end = e.get();
            }
            if (end != null) {
                if (ticksOut != null) ticksOut[0] = t;
                return end;
            }
            pos = next;
            if (pos.y < bottom) return null;
            double hx = pos.x - p.getX(), hz = pos.z - p.getZ();
            if (hx * hx + hz * hz > maxH * maxH) return null;
        }
        return null;
    }

    /**
     * Best throw to land within {@code tolerance} blocks of {@code dest}, or null. Tries the
     * direct yaw plus small corrections, every pitch in half-degree steps.
     */
    public static Throw solve(ClientPlayerEntity p, Vec3d dest, Entity stopAt, double tolerance) {
        return solve(p, dest, stopAt, tolerance, -75f, 70f);
    }

    /** Same, with the pitch kept between {@code minPitch} (up) and {@code maxPitch} (down): no slow lobs when you're in a hurry. */
    public static Throw solve(ClientPlayerEntity p, Vec3d dest, Entity stopAt, double tolerance, float minPitch, float maxPitch) {
        double dx = dest.x - p.getX(), dz = dest.z - p.getZ();
        float baseYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        // coarse pass (2 degree pitch steps), then a fine pass around the best one
        Throw best = search(p, dest, stopAt, baseYaw - 1.5f, baseYaw + 1.5f, 1.5f, minPitch, maxPitch, 2f, Double.MAX_VALUE);
        if (best == null) return null;
        Throw fine = search(p, dest, stopAt, best.yaw() - 1f, best.yaw() + 1f, 0.5f, best.pitch() - 2f, best.pitch() + 2f, 0.25f, Double.MAX_VALUE);
        if (fine != null && fine.error() < best.error()) best = fine;
        return best.error() <= tolerance ? best : null;
    }

    private static Throw search(ClientPlayerEntity p, Vec3d dest, Entity stopAt, float y0, float y1, float ys,
                                float p0, float p1, float ps, double maxErr) {
        Throw best = null;
        int[] ticks = new int[1];
        double maxH = Math.hypot(dest.x - p.getX(), dest.z - p.getZ()) + 8;
        for (float yaw = y0; yaw <= y1 + 1e-3f; yaw += ys) {
            for (float pitch = p0; pitch <= p1 + 1e-3f; pitch += ps) {
                Vec3d land = simulate(p, yaw, pitch, stopAt, ticks, maxH);
                if (land == null) continue;
                double err = land.distanceTo(dest);
                if (err > maxErr) continue;
                // closest landing wins; between equally good ones, the faster (flatter) throw
                double score = err + ticks[0] * 0.02;
                if (best == null || score < best.error() + best.ticks() * 0.02) best = new Throw(yaw, pitch, land, ticks[0], err);
            }
        }
        return best;
    }

    /** True if a pearl landing at {@code at} sets you down on solid ground (not lava, not the void). */
    public static boolean safeLanding(Vec3d at) {
        var w = mc().world;
        net.minecraft.util.math.BlockPos feet = net.minecraft.util.math.BlockPos.ofFloored(at.add(0, 0.05, 0));
        for (int i = 0; i <= 3; i++) {
            var st = w.getBlockState(feet.down(i));
            if (st.isOf(net.minecraft.block.Blocks.LAVA) || st.isOf(net.minecraft.block.Blocks.FIRE)) return false;
            if (!st.getCollisionShape(w, feet.down(i)).isEmpty()) return true;
        }
        return false;
    }
}
