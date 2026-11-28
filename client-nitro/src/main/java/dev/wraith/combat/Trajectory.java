package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;

/**
 * Where a player's body goes over the next ticks with nothing pressed: vanilla's order (move with
 * the game's own block collision code, then gravity, drag and friction), from a starting position
 * and velocity. Used to know where a knocked-up or blast-launched player will be when your next
 * blast lands, and whether their body will be in a crystal's way.
 */
public final class Trajectory {
    private Trajectory() {}

    /** Player hitbox size. */
    public static final double WIDTH = 0.6, HEIGHT = 1.8;

    /** Feet positions for ticks 0..{@code ticks} (index 0 is the start), all of {@code vel} left to friction. */
    public static Vec3d[] feet(Vec3d start, Vec3d vel, boolean onGround, int ticks) {
        return feet(start, Vec3d.ZERO, vel, onGround, ticks);
    }

    /**
     * Feet positions with two parts to the motion: {@code steady} horizontal speed their own keys
     * keep up (walking, sprinting), and a {@code launch} (knockback) that friction eats tick by tick.
     * Vertically it's all one velocity under gravity and drag. Blocks stop either part.
     */
    public static Vec3d[] feet(Vec3d start, Vec3d steady, Vec3d launch, boolean onGround, int ticks) {
        World w = MinecraftClient.getInstance().world;
        Vec3d[] out = new Vec3d[ticks + 1];
        out[0] = start;
        Vec3d pos = start;
        double lx = launch.x, lz = launch.z, vy = steady.y + launch.y;
        boolean ground = onGround;
        double hw = WIDTH / 2;
        for (int i = 1; i <= ticks; i++) {
            float slip = ground && w != null ? w.getBlockState(BlockPos.ofFloored(pos.x, pos.y - 0.5000001, pos.z)).getBlock().getSlipperiness() : 1f;
            double vx = steady.x + lx, vz = steady.z + lz;
            Vec3d want = new Vec3d(vx, vy, vz);
            Vec3d move = want;
            if (w != null) {
                Box box = new Box(pos.x - hw, pos.y, pos.z - hw, pos.x + hw, pos.y + HEIGHT, pos.z + hw);
                move = Entity.adjustMovementForCollisions(null, want, box, w, List.of());
            }
            boolean hitX = Math.abs(move.x - vx) > 1.0e-7, hitY = Math.abs(move.y - vy) > 1.0e-7, hitZ = Math.abs(move.z - vz) > 1.0e-7;
            pos = pos.add(move);
            ground = hitY && vy < 0;
            double[] v = BlastMath.step(lx, vy, lz, hitX, hitY, hitZ, slip);
            lx = v[0];
            vy = v[1];
            lz = v[2];
            out[i] = pos;
        }
        return out;
    }

    /** The hitbox of a player standing at {@code feet}. */
    public static Box box(Vec3d feet) {
        double hw = WIDTH / 2;
        return new Box(feet.x - hw, feet.y, feet.z - hw, feet.x + hw, feet.y + HEIGHT, feet.z + hw);
    }

    /** The velocity a melee hit from {@code attacker} gives a player at {@code victim} (no sprint bonus). */
    public static Vec3d meleeKnock(Vec3d attacker, Vec3d victim, boolean onGround, float kbResistance) {
        double[] v = BlastMath.meleeKnock(attacker.x - victim.x, attacker.z - victim.z, onGround, kbResistance);
        return new Vec3d(v[0], v[1], v[2]);
    }

    /** Same, with a sprinting, charged hit's extra knockback along {@code sprintYaw} (NaN: not sprinting). */
    public static Vec3d meleeKnock(Vec3d attacker, Vec3d victim, boolean onGround, float kbResistance, double sprintYaw) {
        double[] v = BlastMath.meleeKnock(attacker.x - victim.x, attacker.z - victim.z, onGround, kbResistance, sprintYaw);
        return new Vec3d(v[0], v[1], v[2]);
    }
}
