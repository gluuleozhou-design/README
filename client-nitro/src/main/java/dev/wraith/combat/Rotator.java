package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Point-to-point aiming that moves like a hand on a mouse.
 * <p>
 * Each move is a planned flick: its duration follows Fitts' law (bigger turns take longer,
 * but not proportionally), its speed follows a minimum-jerk profile (accelerate, peak,
 * decelerate), the path bows slightly sideways instead of running dead straight, and longer
 * flicks sometimes overshoot a little and come back with a small correction. The landing point
 * carries a little noise, and once there the aim settles gently. Every frame's movement is
 * converted into whole mouse pixels at your sensitivity and applied through the same method
 * as real mouse input, and your own mouse movement still adds on top.
 */
public final class Rotator {
    private static Vec3d point;
    private static boolean anglesMode, once;
    private static float targetYaw, targetPitch;
    private static float speed = 90f;
    /** The fastest pace allowed, whatever a module asks for: a very fast human flick, never faster. */
    public static final float MAX_SPEED = 210f;
    private static boolean humanize = true;

    private static boolean planned, overshootPending, settling;
    private static long t0, anglesStarted;
    private static float dur;
    private static float sYaw, sPitch, eYaw, ePitch, curve, prevY, prevP;
    private static float noiseYaw, noisePitch;
    private static double accYaw, accPitch;
    private static float expectYaw = Float.NaN, expectPitch;
    private static long lastRequest;

    private Rotator() {}

    /**
     * @param degPerTick overall pace (90 = an average quick player, higher is snappier)
     * @param smooth unused, kept for compatibility
     * @param human curved paths, overshoots and landing noise
     */
    public static void configure(float degPerTick, float smooth, boolean human) {
        speed = degPerTick;
        humanize = human;
    }

    /** Glide to {@code p} once and let go when there (used for short look-backs). */
    public static void aimAtOnce(Vec3d p) {
        aimAt(p);
        once = true;
        anglesStarted = System.currentTimeMillis();
    }

    /** Aim at {@code p} and stay on it until {@link #stop()}. Repeated calls with nearby points keep the current flick. */
    public static void aimAt(Vec3d p) {
        lastRequest = System.currentTimeMillis();
        if (point != null && !anglesMode && p.squaredDistanceTo(point) < 0.36) {
            once = false;
            return; // same target area (callers re-pick jittered points every tick): keep the running flick
        }
        once = false;
        point = p;
        anglesMode = false;
        replan();
    }

    /**
     * Aim at exactly {@code p}: like {@link #aimAt} (a nearby point keeps the running flick, which
     * carries its end along) but the new point is always adopted. For callers whose points are
     * exact, e.g. a spot on a block face that must be hit, where keeping an old point a few
     * centimetres away could leave the crosshair on the wrong face.
     */
    public static void aimAtExact(Vec3d p) {
        lastRequest = System.currentTimeMillis();
        if (point != null && !anglesMode && p.squaredDistanceTo(point) < 0.36) {
            point = p;
            once = false;
            return;
        }
        once = false;
        point = p;
        anglesMode = false;
        replan();
    }

    public static void aimAngles(float yaw, float pitch) {
        once = false;
        point = null;
        anglesMode = true;
        targetYaw = yaw;
        targetPitch = MathHelper.clamp(pitch, -90f, 90f);
        anglesStarted = System.currentTimeMillis();
        replan();
    }

    private static void replan() {
        planned = false;
        settling = false;
        overshootPending = false;
        expectYaw = Float.NaN;
    }

    public static void stop() {
        point = null;
        anglesMode = false;
        once = false;
        planned = false;
        expectYaw = Float.NaN;
    }

    public static boolean isActive() { return point != null || anglesMode; }

    /** True once the current flick has (nearly) landed, so an action now looks like a deliberate click. */
    public static boolean settled() {
        if (!isActive()) return true;
        if (!planned) return false;
        float u = (System.currentTimeMillis() - t0) / Math.max(1f, dur);
        return settling || (!overshootPending && u >= 0.75f);
    }

    /** Smallest angle between the current view direction and {@code p}, in degrees. */
    public static double angleTo(Vec3d p) {
        ClientPlayerEntity pl = MinecraftClient.getInstance().player;
        if (pl == null) return 180;
        float[] r = anglesTo(pl, p);
        float dy = MathHelper.wrapDegrees(r[0] - pl.getYaw());
        float dp = r[1] - pl.getPitch();
        return Math.sqrt(dy * dy + dp * dp);
    }

    static float[] anglesTo(ClientPlayerEntity pl, Vec3d p) {
        Vec3d d = p.subtract(pl.getEyePos());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, h));
        return new float[]{yaw, MathHelper.clamp(pitch, -90f, 90f)};
    }

    /** Degrees of rotation per mouse pixel at the current sensitivity, as vanilla computes it. */
    public static double pixel() {
        double s = MinecraftClient.getInstance().options.getMouseSensitivity().getValue();
        double f = s * 0.6 + 0.2;
        return f * f * f * 8.0 * 0.15;
    }

    private static float[] desired(ClientPlayerEntity pl) {
        if (point != null) return anglesTo(pl, point);
        return new float[]{targetYaw, targetPitch};
    }

    /** Minimum-jerk curve with the peak speed pulled early, like a real flick (fast launch, long brake). */
    private static float minJerk(float u) {
        u = (float) Math.pow(MathHelper.clamp(u, 0f, 1f), 0.8);
        return u * u * u * (10f + u * (-15f + 6f * u));
    }

    private static void plan(ClientPlayerEntity pl, float[] des, boolean correction) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        sYaw = pl.getYaw();
        sPitch = pl.getPitch();
        if (!correction) {
            noiseYaw = humanize ? (float) r.nextGaussian() * 0.18f : 0f;
            noisePitch = humanize ? (float) r.nextGaussian() * 0.14f : 0f;
        }
        float dy = MathHelper.wrapDegrees(des[0] + noiseYaw - sYaw);
        float dp = MathHelper.clamp(des[1] + noisePitch, -90f, 90f) - sPitch;
        float dist = (float) Math.sqrt(dy * dy + dp * dp);
        // capped at what a very fast hand does: a 180 degree flick no quicker than ~75 ms, 90 in ~60
        float pace = 90f / MathHelper.clamp(speed, 20f, MAX_SPEED);
        float variance = humanize ? 0.85f + r.nextFloat() * 0.3f : 1f;
        if (correction) {
            dur = (40f + r.nextFloat() * 25f) * pace;
            overshootPending = false;
        } else {
            // Fitts' law: ~6 degree wide target
            dur = (24f + 30f * (float) (Math.log(1.0 + dist / 6.0) / Math.log(2))) * pace * variance;
            overshootPending = humanize && speed < 200f && dist > 18f && r.nextFloat() < 0.25f; // fast flicks land straight
            if (overshootPending) {
                float os = 1.015f + r.nextFloat() * 0.025f;
                dy *= os;
                dp *= os;
            }
        }
        dur = Math.max(30f, dur);
        eYaw = dy;
        ePitch = dp;
        curve = humanize ? (float) r.nextDouble(-0.06, 0.06) : 0f;
        prevY = prevP = 0f;
        t0 = System.currentTimeMillis();
        planned = true;
        settling = false;
    }

    /** Called every frame. */
    public static void frame(float dt) {
        if (!isActive()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity pl = mc.player;
        if (pl == null || mc.world == null) {
            stop();
            return;
        }
        if (mc.currentScreen != null) {
            // In any screen (Auto Totem's inventory included) your mouse moves the cursor, never the
            // camera: a turn now is something no player can do, and it's exactly what inventory
            // checks look for. Drop the aim; whoever wanted it asks again once the screen is shut.
            stop();
            return;
        }
        // One-shot moves hand control back the moment the player moves the mouse themselves.
        if ((anglesMode || once) && !Float.isNaN(expectYaw)
                && (Math.abs(MathHelper.wrapDegrees(pl.getYaw() - expectYaw)) > 0.75f || Math.abs(pl.getPitch() - expectPitch) > 0.75f)) {
            stop();
            return;
        }
        // A held aim that nobody has refreshed for a second was abandoned: let go of the mouse.
        if (point != null && !once && System.currentTimeMillis() - lastRequest > 1000) {
            stop();
            return;
        }
        if ((anglesMode || once) && System.currentTimeMillis() - anglesStarted > 700) {
            stop();
            return;
        }
        float[] des = desired(pl);
        if (!planned) plan(pl, des, false);

        float stepY, stepP;
        float u = (System.currentTimeMillis() - t0) / dur;
        if (!settling && u < 1f) {
            // The target may have moved since planning: carry the end point along with it.
            float endY = sYaw + eYaw, endP = sPitch + ePitch;
            float driftY = MathHelper.wrapDegrees(des[0] + noiseYaw - endY), driftP = des[1] + noisePitch - endP;
            if (!overshootPending && Math.abs(driftY) + Math.abs(driftP) > 0.05f) {
                if (Math.abs(driftY) + Math.abs(driftP) > 10f) {
                    plan(pl, des, false);
                    u = 0f;
                } else {
                    eYaw += driftY;
                    ePitch += driftP;
                }
            }
            float s = minJerk(u);
            float len = (float) Math.max(1e-3, Math.sqrt(eYaw * eYaw + ePitch * ePitch));
            float bow = curve * len * (float) Math.sin(Math.PI * s);
            float y = eYaw * s + (-ePitch / len) * bow;
            float p = ePitch * s + (eYaw / len) * bow;
            stepY = y - prevY;
            stepP = p - prevP;
            prevY = y;
            prevP = p;
        } else if (overshootPending) {
            plan(pl, des, true); // small correction back onto the target
            stepY = stepP = 0f;
        } else {
            settling = true;
            // Gentle closed-loop settle: no snapping, just easing out the last bit of error.
            float ey = MathHelper.wrapDegrees(des[0] + noiseYaw - pl.getYaw());
            float ep = des[1] + noisePitch - pl.getPitch();
            float k = 1f - (float) Math.exp(-dt * 30f);
            stepY = ey * k;
            stepP = ep * k;
            double px = pixel();
            if ((anglesMode || once) && Math.abs(ey) < px && Math.abs(ep) < px) {
                stop();
                return;
            }
            if (Math.abs(ey) > 1.5f || Math.abs(ep) > 1.5f) {
                // the target moved on: a short new flick (30-40 ms) instead of easing over a quarter second
                plan(pl, des, false);
            }
        }
        apply(pl, stepY, stepP);
    }

    private static void apply(ClientPlayerEntity pl, float dy, float dp) {
        double px = pixel();
        accYaw += dy;
        accPitch += dp;
        long nx = (long) (accYaw / px), ny = (long) (accPitch / px);
        if (nx != 0 || ny != 0) {
            accYaw -= nx * px;
            accPitch -= ny * px;
            // changeLookDirection multiplies by 0.15, exactly as for real mouse input.
            pl.changeLookDirection(nx * px / 0.15, ny * px / 0.15);
        }
        expectYaw = pl.getYaw();
        expectPitch = pl.getPitch();
    }
}
