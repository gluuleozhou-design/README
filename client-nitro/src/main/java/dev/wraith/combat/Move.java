package dev.wraith.combat;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Movement through your own movement keys (W/A/S/D, jump, sprint, sneak), held exactly like
 * fingers would: real key-down and key-up events through Minecraft's input handlers
 * ({@link Input#hold}), never a flipped flag. The bots say which way they want to go in the world; this picks the key
 * combination for that direction from wherever the camera happens to be facing (strafing while
 * aiming somewhere else is just W+A, S+D...). If you press a movement key yourself, the bots let
 * go and give you control back for a moment.
 */
public final class Move {
    private Move() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    private static boolean fwd, back, left, right, jump, sprint;
    private static int jumpTicks, tapTicks, userUntil;
    private static boolean tapBack;
    private static int tick;
    private static boolean driven;

    /** After every module's pre-tick: if no bot drove this tick, run taps and jumps on their own. */
    private static int jumpHeld;

    public static void afterModules() {
        tick++;
        // Safety net: whatever happens, a jump we pressed is let go within 2 ticks.
        if (jump) {
            if (++jumpHeld > 2) {
                Input.restore(mc().options.jumpKey);
                jump = false;
                jumpTicks = 0;
                jumpHeld = 0;
            }
        } else {
            jumpHeld = 0;
        }
        if (!driven) tickTapsAlone();
        driven = false;
    }

    /** True if a bot is steering right now (for the others to stand back). */
    public static boolean drivenBy(Object who) { return owner == who && tick - ownerTick < 3; }

    private static Object owner;
    private static int ownerTick;

    /** Claim the movement keys for this tick; false if another bot already holds them. */
    public static boolean claim(Object who) {
        if (owner != null && owner != who && tick - ownerTick < 3) return false;
        owner = who;
        ownerTick = tick;
        return true;
    }

    // ---------------------------------------------------------------- physical keys

    /** Is this key physically held down right now (keyboard keys only)? */
    public static boolean physicalPressed(KeyBinding k) { return physical(k); }

    /** Your key for {@code k} physically held (keyboard key or mouse button; never with a screen open). */
    private static boolean physical(KeyBinding k) { return Keys.held(k); }

    /** You're steering yourself (any movement key physically held). */
    public static boolean userMoving() {
        var o = mc().options;
        return physical(o.forwardKey) || physical(o.backKey) || physical(o.leftKey) || physical(o.rightKey);
    }

    private static void set(KeyBinding k, boolean want, boolean mine, java.util.function.Consumer<Boolean> remember) {
        if (want) {
            Input.hold(k, true);
            remember.accept(true);
        } else if (mine) {
            Input.restore(k);
            remember.accept(false);
        }
    }

    // ---------------------------------------------------------------- driving

    /**
     * Steer toward world direction {@code wish} (x/z; null or zero = stand still). Called once per
     * tick by whoever is driving.
     */
    public static void drive(Vec3d wish, boolean wantSprint) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return;
        driven = true;
        if (mc().currentScreen != null) {
            releaseMovement(); // never walk with an inventory open: a player can't
            return;
        }
        if (userMoving()) userUntil = tick + 10;
        if (tick < userUntil) {
            releaseMovement();
            return;
        }
        boolean f = false, b = false, l = false, r = false;
        if (wish != null && wish.horizontalLengthSquared() > 1e-4) {
            float wishYaw = (float) Math.toDegrees(Math.atan2(wish.z, wish.x)) - 90f;
            float rel = MathHelper.wrapDegrees(wishYaw - p.getYaw());
            // 8 directions, like WASD: within 67.5 degrees counts for each axis
            f = Math.abs(rel) < 67.5f;
            b = Math.abs(rel) > 112.5f;
            l = rel < -22.5f && rel > -157.5f;
            r = rel > 22.5f && rel < 157.5f;
        }
        if (tapTicks > 0) { // a W-tap or S-tap is running: forward released (and back held for an S-tap)
            tapTicks--;
            f = false;
            if (tapBack) b = true;
        }
        var o = mc().options;
        set(o.forwardKey, f, fwd, v -> fwd = v);
        set(o.backKey, b, back, v -> back = v);
        set(o.leftKey, l, left, v -> left = v);
        set(o.rightKey, r, right, v -> right = v);
        set(o.sprintKey, wantSprint && f && !b && tapTicks == 0, sprint, v -> sprint = v);
        if (jumpTicks > 0) {
            jumpTicks--;
            set(o.jumpKey, true, jump, v -> jump = v);
        } else {
            set(o.jumpKey, false, jump, v -> jump = v);
        }
    }

    /** Press jump for one tick (a jump, not a hold). */
    public static void jump() {
        jumpTicks = 1;
        Input.hold(mc().options.jumpKey, true);
        jump = true;
    }

    /** W-tap (forward let go) or S-tap (back held) for {@code ticks}: resets sprint so the next hit knocks back. */
    public static void tap(boolean sTap, int ticks) {
        tapBack = sTap;
        tapTicks = Math.max(tapTicks, ticks);
        var o = mc().options;
        Input.hold(o.forwardKey, false);
        if (sTap && !o.backKey.isPressed()) {
            Input.hold(o.backKey, true);
            back = true;
        }
    }

    /**
     * Applies a tap on its own (no bot driving): for Combo Tap while you move yourself. Called at
     * the start of every tick.
     */
    public static void tickTapsAlone() {
        if (tapTicks <= 0 && !jump && !(back && tapBack)) return;
        var o = mc().options;
        if (tapTicks > 0) {
            tapTicks--;
            Input.hold(o.forwardKey, false);
            if (tapBack) {
                Input.hold(o.backKey, true);
                back = true;
            }
            Input.hold(o.sprintKey, false);
        } else {
            if (back && tapBack) {
                Input.restore(o.backKey);
                back = false;
            }
            Input.restore(o.forwardKey);
            if (sprintModuleOn()) Input.hold(o.sprintKey, true);
            else Input.restore(o.sprintKey);
        }
        if (jumpTicks > 0) jumpTicks--;
        else if (jump) {
            Input.restore(o.jumpKey);
            jump = false;
        }
    }

    private static boolean sprintModuleOn() {
        var w = dev.wraith.WraithClient.get();
        return w != null && w.modules().get(dev.wraith.module.impl.movement.Sprint.class).isEnabled();
    }

    public static boolean tapping() { return tapTicks > 0; }

    /** Let go of every movement key we're holding (your own presses stay). */
    public static void releaseMovement() {
        var o = mc().options;
        if (fwd) Input.restore(o.forwardKey);
        if (back) Input.restore(o.backKey);
        if (left) Input.restore(o.leftKey);
        if (right) Input.restore(o.rightKey);
        if (sprint) Input.restore(o.sprintKey);
        if (jump) Input.restore(o.jumpKey);
        fwd = back = left = right = sprint = jump = false;
    }

    // ---------------------------------------------------------------- terrain sense

    /** Would walking {@code dist} blocks along {@code dir} drop you more than {@code maxDrop} blocks (or into lava)? */
    public static boolean unsafe(Vec3d dir, double dist, int maxDrop) {
        ClientPlayerEntity p = mc().player;
        if (p == null || dir == null || dir.horizontalLengthSquared() < 1e-4) return false;
        Vec3d d = new Vec3d(dir.x, 0, dir.z).normalize().multiply(dist);
        Box moved = p.getBoundingBox().offset(d.x, 0, d.z);
        // lava, fire or a cactus where you'd step: just as bad as a drop
        net.minecraft.util.math.BlockPos at = net.minecraft.util.math.BlockPos.ofFloored(p.getPos().add(d.x, 0, d.z));
        for (int dy = -1; dy <= 0; dy++) {
            var st = mc().world.getBlockState(at.up(dy));
            if (st.isOf(net.minecraft.block.Blocks.LAVA) || st.isOf(net.minecraft.block.Blocks.FIRE) || st.isOf(net.minecraft.block.Blocks.CACTUS)
                    || st.isOf(net.minecraft.block.Blocks.MAGMA_BLOCK) && dy == -1) return true;
        }
        if (!mc().world.isSpaceEmpty(p, moved.contract(0.05))) return false; // a wall: not a fall
        for (int i = 1; i <= maxDrop; i++) {
            Box below = moved.offset(0, -i, 0);
            if (!mc().world.isSpaceEmpty(p, below)) return false; // ground within the drop
        }
        return true;
    }

    /** Horizontal unit direction from {@code from} to {@code to}. */
    public static Vec3d dir(Vec3d from, Vec3d to) {
        Vec3d d = new Vec3d(to.x - from.x, 0, to.z - from.z);
        return d.lengthSquared() < 1e-6 ? Vec3d.ZERO : d.normalize();
    }

    /** {@code d} turned 90 degrees (side = +1 right, -1 left, from the direction you face along d). */
    public static Vec3d side(Vec3d d, int side) { return new Vec3d(-d.z * side, 0, d.x * side); }
}
