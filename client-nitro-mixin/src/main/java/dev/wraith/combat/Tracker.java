package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Continuous target tracking (Trigger Bot, Auto Mace, Stun Slam, Kill Aura, Double Pop).
 * <p>
 * Modelled on how people track: the aim behaves like a damped spring (it lags a fast-moving
 * target a little, catches up, and can overshoot slightly), the point it follows drifts slowly
 * around the hitbox instead of sitting on one exact spot, there's a faint hand tremor, and
 * once the crosshair is on the hitbox the pull relaxes. Movement goes out in whole mouse
 * pixels on top of your own mouse input. Point-to-point flicks ({@link Rotator}) take priority.
 */
public final class Tracker {
    private static Vec3d want;
    private static float wantSpeed;
    private static boolean wantVertical;
    private static int wantPriority = Integer.MIN_VALUE;
    private static double accYaw, accPitch;
    private static float vYaw, vPitch;
    private static float driftY, driftP, driftVY, driftVP;
    private static float time;
    private static boolean tracking;
    private static boolean onTargetHint;

    private Tracker() {}

    /**
     * @param speed responsiveness (about 8 = relaxed, 15 = sharp, 30+ = very fast)
     * @param priority higher wins when several modules ask in the same frame
     */
    public static void request(Vec3d point, float speed, boolean vertical, int priority) {
        if (point == null || priority < wantPriority) return;
        want = point;
        wantSpeed = speed;
        wantVertical = vertical;
        wantPriority = priority;
    }

    /** Lets a module say the crosshair is already on the hitbox, so the pull relaxes. */
    public static void onTarget(boolean b) { onTargetHint = b; }

    public static boolean isTracking() { return tracking; }

    public static void reset() {
        want = null;
        wantPriority = Integer.MIN_VALUE;
        vYaw = vPitch = 0f;
        accYaw = accPitch = 0;
        tracking = false;
    }

    /** Called every frame after the modules. */
    public static void frame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        Vec3d target = want;
        float speed = wantSpeed;
        boolean vertical = wantVertical;
        boolean relaxed = onTargetHint;
        want = null;
        wantPriority = Integer.MIN_VALUE;
        onTargetHint = false;
        if (target == null || p == null || mc.currentScreen != null || Rotator.isActive() || dt <= 0f) {
            tracking = false;
            vYaw *= 0.5f;
            vPitch *= 0.5f;
            accYaw = accPitch = 0;
            return;
        }
        tracking = true;
        time += dt;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // Slow random walk of the aim point offset (degrees), pulled back towards zero.
        driftVY += (float) (r.nextGaussian() * 6.0 * dt) - driftY * 2.5f * dt;
        driftVP += (float) (r.nextGaussian() * 4.0 * dt) - driftP * 2.5f * dt;
        driftVY *= (float) Math.exp(-dt * 3);
        driftVP *= (float) Math.exp(-dt * 3);
        driftY = MathHelper.clamp(driftY + driftVY * dt, -1.2f, 1.2f);
        driftP = MathHelper.clamp(driftP + driftVP * dt, -0.9f, 0.9f);

        Vec3d d = target.subtract(p.getEyePos());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        float yawT = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f + driftY;
        float pitchT = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(d.y, h)) + driftP, -90f, 90f);
        float ey = MathHelper.wrapDegrees(yawT - p.getYaw());
        float ep = vertical ? pitchT - p.getPitch() : 0f;

        // Damped spring: omega from speed, slightly under-damped for a natural tiny overshoot.
        float omega = speed * (relaxed ? 0.35f : 0.75f);
        float zeta = 0.78f;
        vYaw += (omega * omega * ey - 2f * zeta * omega * vYaw) * dt;
        vPitch += (omega * omega * ep - 2f * zeta * omega * vPitch) * dt;
        float maxV = Math.min(2600f, 300f + speed * 40f); // deg/s: never faster than a very fast hand tracks
        vYaw = MathHelper.clamp(vYaw, -maxV, maxV);
        vPitch = MathHelper.clamp(vPitch, -maxV, maxV);
        // Faint tremor.
        float tremor = (float) (Math.sin(time * 37.0) * 0.6 + Math.sin(time * 23.0 + 1.3) * 0.4) * 0.35f;
        float stepY = vYaw * dt + tremor * dt;
        float stepP = vPitch * dt + tremor * 0.6f * dt;

        double px = Rotator.pixel();
        accYaw += stepY;
        accPitch += stepP;
        long nx = (long) (accYaw / px), ny = (long) (accPitch / px);
        if (nx == 0 && ny == 0) return;
        accYaw -= nx * px;
        accPitch -= ny * px;
        p.changeLookDirection(nx * px / 0.15, ny * px / 0.15);
    }
}
