package dev.wraith.module.impl.movement;

import dev.wraith.combat.BridgeMath;
import dev.wraith.combat.Input;
import dev.wraith.combat.Interact;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Keys;
import dev.wraith.combat.Rotator;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;

/**
 * God bridging, done for you with your own keys, in any of the eight directions and upwards.
 * <p>
 * The bridge goes the way you're walking when it starts (or the way your keys would walk you):
 * straight back from the camera with S, along a side with S and D (or A) at 45 degrees, or
 * diagonally. You walk backwards off the end looking down, and each block goes onto the side of
 * one that's there: along a side that's the last block's end; diagonally it's a staircase of
 * blocks touching by their sides, two per diagonal step. Jump while bridging and it climbs: while
 * your feet are high enough it puts blocks under where you'll come down, one row up (a block on top
 * of the bridge, then along from it), easing off the keys in the air so you come down close to them.
 * <p>
 * It keeps a god bridger's rhythm: a steady walk, a steady camera (the yaw barely moves, the pitch
 * gives a small nod per block), and one right click per block the moment the next block's spot comes
 * into view under the crosshair. Each tick {@link BridgeMath#plan} works out where you'll be over
 * nothing in the next few ticks and which face the crosshair can land on from where your eyes will
 * be by then, keeping the camera within a few degrees of where it is; a bigger turn only happens when
 * nothing else can get a block down in time (a corner, a drift), and sneak only as the very last
 * resort. Checked offline against vanilla's movement over thousands of blocks: straight (at 0 and 45
 * degrees), diagonal, turning, climbing: no falls, a block every 4 to 5 ticks at walking speed,
 * sneaking under 1% of the time, the camera moving about a degree per tick.
 * <p>
 * Changing direction is like Scaffold: tap A or D (while holding S) and the bridge turns 45 degrees
 * that way, from wherever you are; or flick your camera round and it goes straight back from where
 * you now look. Diagonal bridges turn the camera to look straight back along them (that's where a
 * diagonal bridge keeps its rhythm).
 */
public final class AutoGodBridge extends Module {
    public final ModeSetting camera = add(new ModeSetting("Camera",
            "Your angle: keeps the camera how you hold it (straight back, or 45 degrees off for S + D/A). 45 degrees: the classic god bridge look. Straight back: S only",
            "Your angle", "Your angle", "45 degrees", "Straight back"));
    public final ModeSetting side = add(new ModeSetting("Side", "45 degrees: which way the camera turns from straight back (Auto: whichever you're closer to)", "Auto", "Auto", "Left", "Right"));
    public final ModeSetting start = add(new ModeSetting("Start",
            "Hold back key: bridges while you hold S at the end of a bridge. While enabled: whenever the module is on and you're at an edge with blocks in hand",
            "Hold back key", "Hold back key", "While enabled"));
    public final BooleanSetting climb = add(new BooleanSetting("Climb when you jump", "Jump while bridging and it builds one row up under where you'll land", true));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed",
            "How quick the camera corrections are (90 a quick player, 210 the fastest a hand flicks; below 75 climbs can come up short)", 170, 60, 210, 5));
    public final BooleanSetting safety = add(new BooleanSetting("Safety sneak", "Last resort: if no block can go down in time, sneak for a tick rather than walk off", true));
    public final BooleanSetting steer = add(new BooleanSetting("Turn with A / D",
            "While bridging, tap A or D to turn the bridge 45 degrees that way (a flick of the camera turns it too)", true));
    public final BooleanSetting autoSwitch = add(new BooleanSetting("Switch to blocks", "Switch to a stack of full blocks in your hotbar (one number key)", true));
    public final BooleanSetting brace = nitro(new BooleanSetting("Brace when hit",
            "Take a hit while bridging and it holds sneak until you're steady again, so the knockback can't slide you off the edge when you land", true));
    public final NumberSetting warnAt = nitro(new NumberSetting("Warn at",
            "Tell you once when your bridge blocks (hotbar and inventory) drop to this many (0 = off)", 32, 0, 128, 8).suffix(" blocks"));
    public final BooleanSetting showLeft = nitro(new BooleanSetting("Blocks left", "Show how many bridge blocks you have left in the module list", true));

    private boolean active, waitRelease, prevLeft, prevRight;
    private float straightOff = 45f, lastAimYaw = Float.NaN;
    private int userTurnTicks;
    private float lastGap;
    private BridgeMath.Plan plan;
    private int airTicks, placed;
    private final boolean[] held = new boolean[5];
    private String status = "";
    private final Map<Long, Boolean> cache = new HashMap<>();
    private long placedCell = Long.MIN_VALUE;
    private int braceTicks, blocksLeft = -1;
    private boolean warned;

    public AutoGodBridge() {
        super("Auto God Bridge", "God bridges in a steady rhythm with your own keys, any direction, turns with A/D, climbs when you jump", Category.MOVEMENT);
        icon(Icon.BRIDGE);
    }

    @Override
    protected void onDisable() { stop(); }

    // ------------------------------------------------------------------ keys

    private KeyBinding[] moveKeys() {
        GameOptions o = MinecraftClient.getInstance().options;
        return new KeyBinding[]{o.forwardKey, o.backKey, o.leftKey, o.rightKey, o.sneakKey};
    }

    /** Your W, S, A, D and sneak keys as the bridge needs them: pressed or let go, every tick (your own fingers on them don't count while it bridges). */
    private void keys(boolean fwd, boolean back, boolean left, boolean right, boolean sneak) {
        KeyBinding[] k = moveKeys();
        boolean[] want = {fwd, back, left, right, sneak};
        for (int i = 0; i < k.length; i++) {
            if (want[i] || held[i] || k[i].isPressed()) Input.hold(k[i], want[i]);
            held[i] = true;
        }
    }

    private void stop() {
        if (active) {
            Rotator.stop();
            KeyBinding[] k = moveKeys();
            for (int i = 0; i < k.length; i++) if (held[i]) Input.restore(k[i]);
        }
        java.util.Arrays.fill(held, false);
        active = false;
        plan = null;
        lastAimYaw = Float.NaN;
        userTurnTicks = 0;
    }

    // ------------------------------------------------------------------ blocks

    private static boolean bridgeBlock(ItemStack s) {
        if (!(s.getItem() instanceof BlockItem bi)) return false;
        Block b = bi.getBlock();
        MinecraftClient mc = MinecraftClient.getInstance();
        BlockState st = b.getDefaultState();
        return st.isFullCube(mc.world, BlockPos.ORIGIN) && !st.hasBlockEntity() && st.getBlock().getDefaultState().isSolidBlock(mc.world, BlockPos.ORIGIN)
                && !(b instanceof net.minecraft.block.FallingBlock);
    }

    /** Hotbar slot of the blocks to bridge with: the ones in hand, else the biggest stack. */
    private static int blockSlot(ClientPlayerEntity p) {
        if (bridgeBlock(p.getMainHandStack())) return p.getInventory().selectedSlot;
        int best = -1, count = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (bridgeBlock(s) && s.getCount() > count) {
                best = i;
                count = s.getCount();
            }
        }
        return best;
    }

    private static long key(int x, int y, int z) { return BlockPos.asLong(x, y, z); }

    /** Every bridge block you carry, hotbar and inventory. */
    private static int countBlocks(ClientPlayerEntity p) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (bridgeBlock(s)) n += s.getCount();
        }
        return n;
    }

    /** Blocks left, and a heads-up once when they run low (again only after you've restocked). */
    private void stockCheck(ClientPlayerEntity p) {
        blocksLeft = countBlocks(p);
        int at = warnAt.getInt();
        if (at <= 0) return;
        if (blocksLeft > at) warned = false;
        else if (!warned) {
            warned = true;
            dev.wraith.WraithClient.get().notifications().warn("Auto God Bridge", blocksLeft == 0 ? "Out of bridge blocks" : blocksLeft + " bridge blocks left");
        }
    }

    /** The world as the planner sees it: cells you could stand on or click the side of (looked up once per tick). */
    private BridgeMath.Grid grid(ClientWorld w) {
        cache.clear();
        return (x, y, z) -> {
            long k = key(x, y, z);
            if (k == placedCell) return true; // the block just placed this tick, before the world shows it
            return cache.computeIfAbsent(k, kk -> {
                BlockPos b = new BlockPos(x, y, z);
                BlockState st = w.getBlockState(b);
                return !st.isReplaceable() && !st.getCollisionShape(w, b).isEmpty();
            });
        };
    }

    // ------------------------------------------------------------------ starting

    /** One of the eight directions closest to (x, z), as {dx, dz}. */
    private static int[] snap8(double x, double z) {
        double a = Math.atan2(z, x);
        int o = (int) Math.round(a / (Math.PI / 4));
        int[][] d = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
        return d[Math.floorMod(o, 8)];
    }

    /** The way you're going: your motion if you're moving, else the way your keys would take you, else straight back from the camera. */
    private static int[] direction(MinecraftClient mc, ClientPlayerEntity p) {
        Vec3d v = p.getVelocity();
        if (v.x * v.x + v.z * v.z > 0.04 * 0.04) return snap8(v.x, v.z);
        GameOptions o = mc.options;
        double fw = (Keys.held(o.forwardKey) ? 1 : 0) - (Keys.held(o.backKey) ? 1 : 0);
        double st = (Keys.held(o.leftKey) ? 1 : 0) - (Keys.held(o.rightKey) ? 1 : 0);
        if (fw == 0 && st == 0) fw = -1;
        double yr = Math.toRadians(p.getYaw()), sin = Math.sin(yr), cos = Math.cos(yr);
        return snap8(st * cos - fw * sin, fw * cos + st * sin);
    }

    private static float backYaw(int dx, int dz) { return (float) Math.toDegrees(Math.atan2(-dz, -dx)) - 90f; }

    /** Starts a plan when you're at the end of a bridge going {@code d}, or returns null. */
    private BridgeMath.Plan begin(MinecraftClient mc, ClientPlayerEntity p, BridgeMath.Grid g) {
        if (!p.isOnGround() || p.getPitch() < 40f) return null;
        int[] d = direction(mc, p);
        int level = MathHelper.floor(p.getY() + 1e-3) - 1;
        double l = Math.sqrt(d[0] * d[0] + d[1] * d[1]);
        // only right at an edge (nothing under the way you go within a block and a half), never
        // when you're just walking backwards with blocks in hand
        boolean edge = false;
        for (double s = 0.3; s <= 1.51 && !edge; s += 0.3) edge = !BridgeMath.supported(g, p.getX() + d[0] / l * s, p.getZ() + d[1] / l * s, level);
        if (!edge) return null;
        float rel = MathHelper.wrapDegrees(p.getYaw() - backYaw(d[0], d[1]));
        float off;
        if (camera.is("Straight back")) off = 0;
        else if (camera.is("45 degrees")) off = side.is("Left") ? -45 : side.is("Right") ? 45 : rel < 0 ? -45 : 45;
        else off = Math.abs(rel) < 22.5f ? 0 : rel < 0 ? -45 : 45;
        straightOff = off;
        return newPlan(d[0], d[1], p, level);
    }

    /** A plan going (dx, dz) from where you are now, at {@code level}. */
    private BridgeMath.Plan newPlan(int dx, int dz, ClientPlayerEntity p, int level) {
        // diagonal bridges look straight back along them (that's where they keep a rhythm);
        // straight ones at the angle you chose
        float off = dx != 0 && dz != 0 ? 0 : straightOff;
        BridgeMath.Plan pl = BridgeMath.Plan.start(dx, dz, p.getX(), p.getZ(), MathHelper.floor(p.getX()), MathHelper.floor(p.getZ()), off, level);
        pl.climb = climb.get();
        pl.safety = safety.get();
        pl.aimSpeed(aimSpeed.get());
        return pl;
    }

    private static int[] dirOf(BridgeMath.Plan pl) { return new int[]{(int) Math.round(pl.dirX * 1.0001 / Math.max(Math.abs(pl.dirX), Math.abs(pl.dirZ))), (int) Math.round(pl.dirZ * 1.0001 / Math.max(Math.abs(pl.dirX), Math.abs(pl.dirZ)))}; }

    /**
     * Turning, like Scaffold: a tap of A or D turns the bridge 45 degrees that way; a flick of
     * the camera well away from where the bridge has it (and held there) points the bridge
     * straight back from where you now look. True if the plan changed.
     */
    private boolean steerTick(MinecraftClient mc, ClientPlayerEntity p) {
        GameOptions o = mc.options;
        boolean l = Keys.held(o.leftKey), r = Keys.held(o.rightKey);
        boolean tapL = l && !prevLeft, tapR = r && !prevRight;
        prevLeft = l;
        prevRight = r;
        int[] d = dirOf(plan);
        int level = plan.groundLevel;
        if (steer.get() && (tapL ^ tapR)) {
            // A pushes you to the camera's left, D to its right: the bridge bends 45 degrees that way
            double[] side = BridgeMath.keyDirPublic(new boolean[]{false, false, tapL, tapR}, p.getYaw());
            double nx = plan.dirX + side[0], nz = plan.dirZ + side[1];
            int[] nd = snap8(nx, nz);
            if (nd[0] != d[0] || nd[1] != d[1]) {
                plan = newPlan(nd[0], nd[1], p, level);
                return true;
            }
        }
        // a flick of the camera: well off where the bridge has been aiming it, for a few ticks
        float gap = Float.isNaN(lastAimYaw) ? 0f : Math.abs(MathHelper.wrapDegrees(p.getYaw() - lastAimYaw));
        boolean closing = gap < lastGap - 2f; // the bridge's own turn catching up, not you
        lastGap = gap;
        if (gap > 50f && !closing) {
            if (++userTurnTicks >= 3) {
                userTurnTicks = 0;
                double yr = Math.toRadians(p.getYaw());
                int[] nd = snap8(Math.sin(yr), -Math.cos(yr)); // straight back from the camera
                if (nd[0] != d[0] || nd[1] != d[1]) {
                    straightOff = 0;
                    plan = newPlan(nd[0], nd[1], p, level);
                    return true;
                }
            }
        } else {
            userTurnTicks = 0;
        }
        return false;
    }

    // ------------------------------------------------------------------ the bridge

    private BridgeMath.Body body(ClientPlayerEntity p, boolean jump) {
        BridgeMath.Body b = new BridgeMath.Body();
        b.x = p.getX();
        b.y = p.getY();
        b.z = p.getZ();
        Vec3d v = p.getVelocity();
        b.vx = v.x;
        b.vy = v.y;
        b.vz = v.z;
        b.eyeH = p.getEyeHeight(p.getPose());
        b.onGround = p.isOnGround();
        b.jumpHeld = jump;
        b.yaw = p.getYaw();
        b.pitch = p.getPitch();
        return b;
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null || mc.currentScreen != null || p.getAbilities().flying || p.isTouchingWater() || p.hasVehicle()) {
            stop();
            return;
        }
        boolean backHeld = Keys.held(mc.options.backKey);
        boolean wants = start.is("While enabled") || backHeld;
        if (!backHeld) waitRelease = false;
        if (waitRelease && start.is("Hold back key")) wants = false; // you took the camera: not again until you press S anew
        int slot = blockSlot(p);
        if (active || wants) stockCheck(p);
        if (!wants || slot < 0 || Keys.held(mc.options.forwardKey)) { // your own finger on W (not the bridge's braking press): you're walking off
            status = slot < 0 ? "no blocks" : "";
            stop();
            return;
        }
        if (p.getInventory().selectedSlot != slot) {
            if (!autoSwitch.get()) {
                stop();
                return;
            }
            if (InvUtil.canSwitch(slot)) InvUtil.select(slot);
        }
        placedCell = Long.MIN_VALUE;
        BridgeMath.Grid g = grid(w);
        if (!active) {
            plan = begin(mc, p, g);
            if (plan == null) return;
            active = true;
            airTicks = 0;
            placed = 0;
            prevLeft = Keys.held(mc.options.leftKey);
            prevRight = Keys.held(mc.options.rightKey);
            lastAimYaw = Float.NaN;
        }

        // ---- still on it?
        if (p.isOnGround()) airTicks = 0;
        else airTicks++;
        if (p.getY() < plan.groundLevel + 0.5 || (airTicks > 14 && !plan.stepping)) { // fell or got knocked off: hands off
            status = "off the bridge";
            stop();
            return;
        }
        if (p.isOnGround()) steerTick(mc, p);
        double px = -plan.dirZ, pz = plan.dirX;
        double off = (p.getX() - plan.lineX) * px + (p.getZ() - plan.lineZ) * pz;
        if (Math.abs(off) > 1.2) {
            status = "off the line";
            stop();
            return;
        }

        boolean jump = Keys.held(mc.options.jumpKey);
        BridgeMath.Body b = body(p, jump);
        double reach = Interact.reach();
        BridgeMath.Step st = BridgeMath.plan(g, plan, b, false, reach);

        // ---- the click: the crosshair on a face that fills a cell the bridge needs
        HitResult hr = mc.crosshairTarget;
        if (hr instanceof BlockHitResult bhr && hr.getType() == HitResult.Type.BLOCK && bridgeBlock(p.getMainHandStack())) {
            Direction f = bhr.getSide();
            BlockPos c = bhr.getBlockPos().offset(f);
            if (f != Direction.DOWN && BridgeMath.has(st.cells, c.getX(), c.getY(), c.getZ()) && w.getBlockState(c).isReplaceable()
                    && !BridgeMath.bodyIn(b.x, b.y, b.z, c.getX(), c.getY(), c.getZ()) && Input.use()) {
                placed++;
                placedCell = key(c.getX(), c.getY(), c.getZ());
                st = BridgeMath.plan(g, plan, b, true, reach);
            }
        }
        status = st.status;

        // ---- brace: a hit's knockback carries on after you land; sneak keeps you on the edge till it's spent
        if (brace.get()) {
            if (p.hurtTime >= 9) braceTicks = 12;
            else if (braceTicks > 0 && p.isOnGround() && Math.hypot(p.getVelocity().x, p.getVelocity().z) < 0.12) braceTicks = Math.min(braceTicks, 2);
            if (braceTicks > 0) braceTicks--;
        } else braceTicks = 0;

        // ---- keys for this tick, then the camera for the next
        keys(st.fwd, st.back, st.left, st.right, st.sneak || braceTicks > 0);
        if (st.aim) {
            Rotator.configure(aimSpeed.getFloat(), 0f, true);
            if (Math.abs(MathHelper.wrapDegrees(p.getYaw() - st.yaw)) > 0.3f || Math.abs(p.getPitch() - st.pitch) > 0.3f) Rotator.aimAngles(st.yaw, st.pitch);
            lastAimYaw = st.yaw;
        }
    }

    @Override
    public String getSuffix() {
        if (!active || plan == null) return status.isEmpty() ? null : status;
        boolean diag = Math.abs(plan.dirX) > 0.1 && Math.abs(plan.dirZ) > 0.1;
        String s = (diag ? "Diagonal " : "") + (braceTicks > 0 ? "bracing" : status);
        return showLeft.get() && blocksLeft >= 0 ? s + " · " + blocksLeft : s;
    }

    @Override
    public void onWorldChange() {
        active = false;
        java.util.Arrays.fill(held, false);
        plan = null;
    }
}
