package dev.wraith.combat;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.combat.AnchorMacro;
import dev.wraith.module.impl.combat.AutoTotem;
import dev.wraith.module.impl.combat.SafeAnchor;
import dev.wraith.util.Log;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.function.Consumer;

/**
 * The anchor engine behind Anchor Macro, Safe Anchor and Auto Pearl Crystal.
 * <p>
 * Triggers (with your totem or totem slot selected): right click = normal anchor; left + right
 * together = safe anchor. Other modules start "jobs" at a planned cell. Each step is sent only
 * once the crosshair's real raycast is on what that step needs; between steps the camera is
 * already turning towards the next target, so aiming and waiting overlap. Steps go out on
 * the start of client ticks, where vanilla handles your clicks (before the movement packet).
 * <p>
 * Opening a screen aborts a normal or safe macro. A paused job (Double Pop waiting for you to
 * re-totem) survives screens and resumes where it left off.
 */
public final class AnchorController {
    private enum Phase { IDLE, PLACE, CHARGE, SHIELD, DETONATE }

    /** What started the run. */
    public enum Mode { NORMAL, SAFE, JOB }

    private static Phase phase = Phase.IDLE;
    private static Mode mode = Mode.NORMAL;
    private static BlockPos anchor;
    private static BlockHitResult placeHit;
    private static Placements.Plan placePlan;
    private static Placements.Plan shield;
    private static BlockPos shieldCell;
    private static boolean shieldCovered;
    private static int triggerSlot = -1, anchorSlot = -1, glowSlot = -1;
    /** Detonation: why the click hasn't gone out yet, re-charges tried, ticks vanilla's crosshair was off the anchor. */
    private static String stuck;
    private static int recharges, useMisses;
    /** Glowstone clicks sent in this charge step, and the charges the anchor showed when it began (-1 = not begun). */
    private static int chargesSent, chargeBase = -1;
    private static int wait, aimTicks, ticksRun, charges = 1, jobDelay = 1;
    private static boolean safeJob;
    private static java.util.function.BooleanSupplier detonateGate;
    private static int gateWait;
    private static long queuedAt;
    private static Mode queuedMode = Mode.NORMAL;
    private static int confirm, phaseTicks;
    private static boolean rotated, paused, detonateAfter = true;
    private static float savedYaw, savedPitch;
    private static long lastFinish, lastWarn, startedAt;
    private static Consumer<Boolean> onDone;
    /** Aim speed for the next bot job (Crystal Bot sets its own); 0 = Safe Anchor's. */
    public static float jobAimSpeed;
    /** The anchor you just set off: it stays on your screen until the server's update arrives. */
    /** Anchors you set off, until the server's update could have arrived (several: Air Place pops two). */
    private static final java.util.Map<BlockPos, Long> ghosts = new java.util.HashMap<>();
    private static boolean inTick;
    /**
     * This run goes on top of an anchor that just went off (still drawn on your side, already gone on
     * the server's): a plain right click on it with an anchor puts the new anchor straight into
     * that spot on the server ("air place"), the glowstone click charges it there and the trigger
     * click sets it off, all without waiting for the server's update, so it runs the same at any ping.
     */
    private static boolean stackPlace, blind, nextStack;

    private AnchorController() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    private static AnchorMacro macro() { return WraithClient.get().modules().get(AnchorMacro.class); }

    private static SafeAnchor safe() { return WraithClient.get().modules().get(SafeAnchor.class); }

    public static boolean isRunning() { return phase != Phase.IDLE; }

    /** A bot's job (not your own macro) is running. */
    public static boolean isJobRunning() { return phase != Phase.IDLE && mode == Mode.JOB; }

    /** True while a run would be disturbed by opening the inventory (paused jobs are not). */
    public static boolean blocksInventory() { return phase != Phase.IDLE && !paused; }

    private static long pausedAt;

    public static void setPaused(boolean p) {
        if (p && !paused) pausedAt = System.currentTimeMillis();
        paused = p;
        if (p) Rotator.stop();
    }

    public static boolean isPaused() { return paused; }

    /**
     * True for an anchor you set off a moment ago that's still drawn because the server's "it
     * blew up" hasn't arrived yet (one round trip). Clicking it, or placing against it, would be
     * an interaction with a block the server no longer has, so nothing does until it's gone.
     */
    public static boolean isGhost(BlockPos pos) {
        if (pos == null) return false;
        Long at = ghosts.get(pos);
        if (at == null) return false;
        MinecraftClient mc = mc();
        if (mc.world == null || System.currentTimeMillis() - at > ghostLimit() || !mc.world.getBlockState(pos).isOf(Blocks.RESPAWN_ANCHOR)) {
            ghosts.remove(pos);
            return false;
        }
        return true;
    }

    /** The click that would have set it off never went out after all. */
    public static void unmarkGhost(BlockPos pos) { ghosts.remove(pos); }

    /** An anchor was just set off by a click of yours (see {@link #isGhost}). */
    public static void markGhost(BlockPos pos) {
        if (ghosts.size() > 16) ghosts.clear();
        ghosts.put(pos.toImmutable(), System.currentTimeMillis());
    }

    /**
     * How long the server's answer can take: your round trip plus a margin. Past that, an anchor
     * still standing never blew up (the click didn't take), so it's a real one again.
     */
    private static long ghostLimit() {
        MinecraftClient mc = mc();
        var e = mc.getNetworkHandler() == null || mc.player == null ? null : mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
        int ping = e == null ? 100 : e.getLatency();
        return Math.max(250, ping * 2L + 150);
    }

    private static boolean stacking() { return macro().stack.get(); }

    /** The block under your crosshair is a ghost anchor you'd have to wait for (see {@link #isGhost}). */
    private static boolean crosshairOnGhost() {
        if (stacking()) return false; // stacking goes straight on it
        return crosshairOnGhostRaw();
    }

    private static boolean crosshairOnGhostRaw() {
        BlockHitResult hit = Interact.crosshair();
        return hit != null && isGhost(hit.getBlockPos());
    }

    /**
     * Auto Totem (or Air Place) needs your hands: no new macro starts until it's done, so spamming
     * anchors can never lock re-toteming out.
     */
    private static boolean totemNeedsHands() {
        var mods = WraithClient.get().modules();
        return mods.get(AutoTotem.class).isBusy() || mods.get(dev.wraith.module.impl.combat.AutoAirPlace.class).isBusy();
    }

    /** Remember a press to start the moment it can (the current macro ends, the old anchor clears). */
    private static void queue(long now, Mode m) {
        queuedAt = now;
        queuedMode = m;
    }

    // ------------------------------------------------------------------ input

    /**
     * The trigger slot: holding a totem, or your totem slot selected whatever is in it (anything
     * except glowstone or an anchor detonates a charged anchor).
     */
    public static boolean holdingTrigger() {
        ClientPlayerEntity p = mc().player;
        if (p == null) return false;
        if (InvUtil.isTotem(p.getMainHandStack())) return true;
        if (p.getInventory().selectedSlot != Totems.hotbarSlot()) return false;
        return !p.getMainHandStack().isOf(Items.GLOWSTONE) && !p.getMainHandStack().isOf(Items.RESPAWN_ANCHOR);
    }

    private static boolean ready() {
        MinecraftClient mc = mc();
        return WraithClient.get() != null && mc.player != null && mc.world != null && mc.interactionManager != null && mc.currentScreen == null;
    }

    /** Right mouse button pressed in game. @return true to swallow the click. */
    /** Glowstone or an anchor in hand: what a run switches to between its clicks. */
    private static boolean airPlaceBusy() {
        return WraithClient.get().modules().get(dev.wraith.module.impl.combat.AutoAirPlace.class).isBusy();
    }

    private static boolean holdingRunItem() {
        ClientPlayerEntity p = mc().player;
        return p != null && (p.getMainHandStack().isOf(Items.GLOWSTONE) || p.getMainHandStack().isOf(Items.RESPAWN_ANCHOR));
    }

    public static boolean onRightPress(long now) {
        if (!ready()) return false;
        boolean macroOn = macro().isEnabled(), safeOn = safe().isEnabled();
        if ((phase != Phase.IDLE && (holdingTrigger() || holdingRunItem())) || (airPlaceBusy() && holdingRunItem())) {
            // A run is mid-way and has your hand on glowstone or an anchor: your click must never
            // reach vanilla now (it would place or charge something on its own). Spam clicks are
            // kept as the next macro instead.
            if (macroOn || safeOn) {
                boolean chord = safeOn && (ClickRouter.attackDown() || now - ClickRouter.attackAt() <= safe().chordWindow.getInt());
                if (chord || macroOn) queue(now, chord ? Mode.SAFE : Mode.NORMAL);
            }
            return true;
        }
        if (!holdingTrigger()) return false;
        if (!macroOn && !safeOn) return false;
        boolean chord = safeOn && (ClickRouter.attackDown() || now - ClickRouter.attackAt() <= safe().chordWindow.getInt());
        if (!chord && !macroOn) {
            // Safe Anchor only: this right click is the first half of a chord. Keep it from vanilla
            // (a totem right click on an anchor would set it off) and let the left click start it.
            return Interact.crosshair() != null;
        }
        Mode m = chord ? Mode.SAFE : Mode.NORMAL;
        if (phase != Phase.IDLE || crosshairOnGhost() || totemNeedsHands()) {
            // One macro at a time. A press while one runs (or while the last anchor is still on
            // screen) starts the next one the moment it can: spam right click and they chain.
            queue(now, m);
            return true;
        }
        if (startFromCrosshair(m)) return true;
        if (chord) {
            queue(now, Mode.SAFE); // try again next tick rather than handing a totem click to vanilla
            return true;
        }
        return false;
    }

    /** Left mouse button pressed in game. @return true to swallow the click. */
    public static boolean onLeftPress(long now) {
        if (!ready()) return false;
        // mid-run with glowstone or an anchor in hand: a left click would hit or start mining the anchor
        if (airPlaceBusy() && holdingRunItem()) return true; // a left click would start mining Air Place's anchor
        if (phase != Phase.IDLE && holdingRunItem() && (macro().isEnabled() || safe().isEnabled())) {
            if (safe().isEnabled() && mode == Mode.NORMAL && now - startedAt <= safe().chordWindow.getInt()) {
                mode = Mode.SAFE;
                if (phase == Phase.DETONATE) {
                    phase = Phase.SHIELD;
                    phaseTicks = 0;
                }
            }
            return true;
        }
        if (!holdingTrigger() || !safe().isEnabled()) return false;
        int window = safe().chordWindow.getInt();
        if (queuedAt > 0 && now - queuedAt <= window) queuedMode = Mode.SAFE; // a waiting right click becomes a safe anchor
        if (phase != Phase.IDLE) {
            if (mode == Mode.NORMAL && now - startedAt <= window) {
                mode = Mode.SAFE; // right landed first: upgrade the running macro
                if (phase == Phase.DETONATE) {
                    phase = Phase.SHIELD;
                    phaseTicks = 0;
                }
            }
            return true;
        }
        if (ClickRouter.useDown() || now - ClickRouter.useAt() <= window) {
            if (crosshairOnGhost()) queue(now, Mode.SAFE);
            else if (!startFromCrosshair(Mode.SAFE)) queue(now, Mode.SAFE); // try again next tick (the crosshair may be mid-move)
        }
        return true;
    }

    /** @return false if the run was stopped or paused because a screen is open. */
    private static boolean screenCheck() {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.world == null || !mc.player.isAlive()) {
            abort(null);
            return false;
        }
        if (mc.currentScreen == null) return true;
        if (paused) return false;
        // Auto Totem opening the inventory mid-job pauses the job instead of killing it.
        if (mode == Mode.JOB && WraithClient.get().modules().get(AutoTotem.class).isBusy()) setPaused(true);
        else abort(null);
        return false;
    }

    /** Every frame. */
    public static void frame() {
        if (phase != Phase.IDLE) screenCheck();
    }

    /** Every client tick. */
    public static void tick() {
        inTick = true;
        try {
            tickInner();
        } finally {
            inTick = false;
        }
    }

    private static void tickInner() {
        if (phase == Phase.IDLE) {
            // A press that landed while the last macro was running (or while its anchor was still
            // on screen): start it the first tick it can, and run its first step in that same tick.
            if (queuedAt > 0) {
                long age = System.currentTimeMillis() - queuedAt;
                if (age > 600) queuedAt = 0;
                else if (ready() && holdingTrigger() && !crosshairOnGhost() && !totemNeedsHands()) {
                    Mode m = queuedMode;
                    if (startFromCrosshair(m)) queuedAt = 0;
                }
            }
            return;
        }
        if (paused) {
            // Paused for Auto Totem: carry on once it's done and the inventory is closed; never
            // stay paused for long (a paused job used to block every anchor and Crystal Bot until
            // you changed worlds).
            MinecraftClient mc = mc();
            boolean totemDone = !WraithClient.get().modules().get(AutoTotem.class).isBusy();
            if (mc.currentScreen == null && totemDone) {
                paused = false;
                phaseTicks = 0;
                aimTicks = 0;
            } else if (System.currentTimeMillis() - pausedAt > 2500) {
                paused = false;
                abort(null);
                return;
            } else {
                return;
            }
        }
        if (!screenCheck() || paused) return;
        ticksRun++;
        // Something in the way (a player in front of the spot, a block that appeared...) can stop a
        // step from ever going through: never sit on one step, give up and free your hands.
        if (++phaseTicks > 16) {
            abort(phase == Phase.DETONATE && stuck != null ? "Couldn't blow the anchor up: " + stuck : "Something kept getting in the way");
            return;
        }
        if (wait > 0 && --wait > 0) {
            preAim();
            return;
        }
        if (Rotator.isActive()) aimTicks++;
        if (aimTicks > safe().timeout.getInt() + 2) {
            abort("Couldn't find a clear angle");
            return;
        }
        run();
    }

    // ------------------------------------------------------------------ starting

    private static boolean prepareSlots(boolean needAnchor) {
        ClientPlayerEntity p = mc().player;
        // the same slots the sequence you're shown uses (KeyPlans): your number keys for them
        anchorSlot = KeyPlans.anchorSlot(anchorSlot);
        glowSlot = KeyPlans.glowSlot(glowSlot);
        if (needAnchor && anchorSlot < 0) {
            warn("No respawn anchor in your hotbar");
            return false;
        }
        if (glowSlot < 0) {
            warn("No glowstone in your hotbar");
            return false;
        }
        return p != null;
    }

    private static boolean startFromCrosshair(Mode m) {
        BlockHitResult hit = Interact.crosshair();
        if (hit == null) return false;
        ClientWorld world = mc().world;
        BlockPos hp = hit.getBlockPos();
        triggerSlot = mc().player.getInventory().selectedSlot;
        if (isGhost(hp)) {
            // The anchor you just set off, still on your screen. Stacking: the next one goes into its
            // spot right now, the way your own fast second click would. Otherwise wait for it to clear.
            if (!stacking()) return false;
            if (Vec3d.ofCenter(hp).distanceTo(mc().player.getEyePos()) > Interact.reach() - 0.3) return false;
            if (!prepareSlots(true)) return false;
            nextStack = true; // read by begin(), before it may run the first step in this same tick
            begin(hp, hit, null, Phase.PLACE, m, macro().charges.getInt(), macro().detonate.get(), null);
            return true;
        }
        BlockState hs = world.getBlockState(hp);
        if (hs.isOf(Blocks.RESPAWN_ANCHOR)) {
            if (!macro().useExisting.get() || !prepareSlots(false)) return false;
            begin(hp, null, null, Phase.CHARGE, m, macro().charges.getInt(), macro().detonate.get(), null);
            return true;
        }
        BlockPos target = hs.isReplaceable() ? hp : hp.offset(hit.getSide());
        if (!Placements.free(target, Blocks.RESPAWN_ANCHOR) || Vec3d.ofCenter(target).distanceTo(mc().player.getEyePos()) > Interact.reach() - 0.3) return false;
        if (!prepareSlots(true)) return false;
        if (m == Mode.SAFE) {
            Placements.Plan extended = extendedPlan(target);
            if (extended != null) {
                begin(extended.cell(), null, extended, Phase.PLACE, m, macro().charges.getInt(), macro().detonate.get(), null);
                return true;
            }
        }
        begin(target, hit, null, Phase.PLACE, m, macro().charges.getInt(), macro().detonate.get(), null);
        return true;
    }

    /**
     * Safe Anchor "extend": put the anchor one block further away than where you're looking and
     * use the spot you looked at for the shield, when there's room (always, or only when the
     * normal shield spot is blocked, e.g. you're standing in it).
     */
    private static Placements.Plan extendedPlan(BlockPos looked) {
        String mode = safe().extend.get();
        if (mode.equals("Off")) return null;
        ClientPlayerEntity p = mc().player;
        Vec3d d = Vec3d.ofCenter(looked).subtract(p.getPos());
        Direction away = Math.abs(d.x) > Math.abs(d.z) ? (d.x > 0 ? Direction.EAST : Direction.WEST) : (d.z > 0 ? Direction.SOUTH : Direction.NORTH);
        if (mode.equals("When needed")) {
            BlockPos normalShield = looked.offset(away.getOpposite());
            boolean shieldOk = Placements.free(normalShield, Blocks.GLOWSTONE) || !mc().world.getBlockState(normalShield).isReplaceable();
            if (shieldOk) return null;
        }
        BlockPos far = looked.offset(away);
        if (!Placements.free(far, Blocks.RESPAWN_ANCHOR) || Vec3d.ofCenter(far).distanceTo(p.getEyePos()) > Interact.reach() - 0.3) return null;
        if (!Placements.free(looked, Blocks.GLOWSTONE)) return null;
        return Placements.plan(far, Blocks.RESPAWN_ANCHOR, null, false, jitter());
    }

    /**
     * Starts a job: place an anchor by {@code plan}, charge it {@code charges} times and detonate
     * it with the item in {@code slot}. {@code done} receives true on success.
     */
    public static boolean startJob(Placements.Plan plan, int slot, int charges, int stepDelay, Consumer<Boolean> done) {
        return startJob(plan, slot, charges, stepDelay, false, done);
    }

    /**
     * Use an anchor that's already in the world: charge it if it needs charging (or skip straight
     * to setting it off if it's charged), optionally shielded first.
     */
    public static boolean startExistingJob(BlockPos pos, int slot, int charges, boolean safe, Consumer<Boolean> done) {
        return startExistingJob(pos, slot, charges, safe, null, done);
    }

    /** Same, set off only once {@code gate} allows it (see {@link #startJob}). */
    public static boolean startExistingJob(BlockPos pos, int slot, int charges, boolean safe,
                                           java.util.function.BooleanSupplier gate, Consumer<Boolean> done) {
        if (phase != Phase.IDLE || !ready() || !prepareSlots(false)) return false; // no anchor item needed: it's already placed
        BlockState st = mc().world.getBlockState(pos);
        if (!st.isOf(Blocks.RESPAWN_ANCHOR)) return false;
        triggerSlot = slot;
        jobDelay = 1;
        safeJob = safe;
        detonateGate = gate;
        gateWait = 0;
        boolean charged = st.get(RespawnAnchorBlock.CHARGES) > 0;
        begin(pos, null, null, charged ? (safe ? Phase.SHIELD : Phase.DETONATE) : Phase.CHARGE, Mode.JOB, charges, true, done);
        return true;
    }

    /** @param safe shield the anchor (Safe Anchor's glowstone wall) before detonating */
    public static boolean startJob(Placements.Plan plan, int slot, int charges, int stepDelay, boolean safe, Consumer<Boolean> done) {
        return startJob(plan, slot, charges, stepDelay, safe, null, done);
    }

    /**
     * @param gate if not null, the anchor is placed and charged straight away but only set off once
     *             this says so (a crystal spike: the anchor goes off the moment their damage
     *             immunity from the crystal ends, for a second pop). Gives up waiting after 14 ticks.
     */
    public static boolean startJob(Placements.Plan plan, int slot, int charges, int stepDelay, boolean safe,
                                   java.util.function.BooleanSupplier gate, Consumer<Boolean> done) {
        if (phase != Phase.IDLE || !ready() || !prepareSlots(true)) return false;
        triggerSlot = slot;
        jobDelay = stepDelay;
        safeJob = safe;
        detonateGate = gate;
        gateWait = 0;
        begin(plan.cell(), null, plan, Phase.PLACE, Mode.JOB, charges, true, done);
        return true;
    }

    private static void begin(BlockPos pos, BlockHitResult hit, Placements.Plan plan, Phase first, Mode m, int ch, boolean det, Consumer<Boolean> done) {
        ClientPlayerEntity p = mc().player;
        mode = m;
        confirm = 0;
        phaseTicks = 0;
        if (m != Mode.JOB) {
            safeJob = false;
            detonateGate = null;
        }
        startedAt = System.currentTimeMillis();
        ticksRun = 0;
        stackPlace = nextStack;
        nextStack = false;
        blind = false;
        anchor = pos;
        placeHit = hit;
        placePlan = plan;
        phase = first;
        charges = Math.max(1, Math.min(4, ch));
        detonateAfter = det;
        stuck = null;
        recharges = 0;
        chargesSent = 0;
        chargeBase = -1;
        useMisses = 0;
        onDone = done;
        wait = 0;
        aimTicks = 0;
        rotated = false;
        paused = false;
        shield = null;
        shieldCell = null;
        savedYaw = p.getYaw();
        savedPitch = p.getPitch();
        SafeAnchor s = safe();
        float speed = m == Mode.JOB && jobAimSpeed > 0 ? jobAimSpeed : s.aimSpeed.getFloat();
        Rotator.configure(speed, s.smoothing.getFloat(), s.humanize.get());
        // The first step goes out on the tick, exactly where your own click would be handled: right
        // away when this starts inside a tick (a queued press), else at the next one.
        if (inTick) run();
    }

    // ------------------------------------------------------------------ steps

    private static void run() {
        for (int guard = 0; guard < 8 && phase != Phase.IDLE && !paused; guard++) {
            // With Safe Anchor on, a normal macro holds detonation one tick so a late left click
            // can still upgrade it.
            if (phase == Phase.DETONATE && mode == Mode.NORMAL && safe().isEnabled()
                    && System.currentTimeMillis() - startedAt < Math.min(90, safe().chordWindow.getInt())) {
                wait = Math.max(wait, 1);
                return;
            }
            boolean acted = switch (phase) {
                case PLACE -> place();
                case CHARGE -> charge();
                case SHIELD -> shield();
                case DETONATE -> detonate();
                default -> false;
            };
            if (!acted || wait > 0) return;
        }
    }

    private static int stepDelay() {
        return switch (mode) {
            case SAFE -> safe().stepDelay.getInt();
            case JOB -> jobDelay;
            default -> macro().stepDelay.tunedInt();
        };
    }

    /** A step was sent: schedule the next one and start turning towards it already. */
    private static boolean sent(Phase next) {
        confirm = 0;
        phaseTicks = 0;
        phase = next;
        wait = stepDelay();
        aimTicks = 0;
        Rotator.stop();
        if (next == Phase.IDLE) return finish(true);
        preAim();
        return true;
    }

    private static boolean skip(Phase next) {
        if (next == Phase.IDLE) return finish(true);
        phaseTicks = 0;
        phase = next;
        return true;
    }

    /** Turns the camera towards what the current phase will need, if it isn't there yet. */
    private static void preAim() {
        if (paused || mc().player == null) return;
        Vec3d pt = switch (phase) {
            case CHARGE -> Interact.crosshairOn(anchor, null) == null ? Interact.bestVisiblePoint(anchor, null, jitter()) : null;
            case SHIELD -> {
                if (shield == null) shield = findShield();
                yield shield != null && shield.hit() == null ? shield.aim() : null;
            }
            case DETONATE -> detonateHit() == null ? detonatePoint() : null;
            default -> null;
        };
        if (pt != null && (mode != Mode.NORMAL || macro().aimAssist.get())) {
            rotated = true;
            Rotator.aimAt(pt);
        }
    }

    private static boolean jitter() { return safe().humanize.get(); }

    private static boolean place() {
        ClientWorld world = mc().world;
        BlockState st = world.getBlockState(anchor);
        if (stackPlace) {
            if (isGhost(anchor)) {
                // air place: a plain click on the spent anchor with an anchor in hand
                BlockHitResult h = Interact.crosshairOn(anchor, null);
                if (h == null || !Input.aimingAt(anchor, h.getSide())) return aim(Interact.bestVisiblePoint(anchor, null, jitter()));
                if (!InvUtil.slotHas(anchorSlot, Items.RESPAWN_ANCHOR)) return abort("No anchor left");
                if (!InvUtil.canSwitch(anchorSlot) || !Interact.use(anchorSlot, h)) return false;
                blind = true;
                return sent(Phase.CHARGE);
            }
            stackPlace = false; // the server's update came first: an ordinary placement now
            st = world.getBlockState(anchor);
        }
        if (st.isOf(Blocks.RESPAWN_ANCHOR)) return skip(Phase.CHARGE);
        if (!st.isReplaceable() || !InvUtil.slotHas(anchorSlot, Items.RESPAWN_ANCHOR)) return abort("The anchor spot was taken");
        BlockHitResult hit = placeHit;
        if (hit != null && !Input.aimingAt(hit.getBlockPos(), hit.getSide())) {
            // Your crosshair moved since the click (it usually does mid-fight): any face that still
            // puts the anchor into the same cell is just as good; otherwise aim back onto one.
            hit = crosshairInto(anchor);
            if (hit == null && placePlan == null) placePlan = Placements.plan(anchor, Blocks.RESPAWN_ANCHOR, null, false, jitter());
            if (hit == null && placePlan == null) return abort("The anchor spot can't be reached any more");
        }
        if (hit == null && placePlan != null) {
            hit = placePlan.hit();
            if (hit == null) hit = crosshairInto(anchor);
            if (hit == null) return aim(placePlan.aim());
        }
        if (hit == null) return abort(null);
        if (!InvUtil.canSwitch(anchorSlot)) return false; // one hotbar switch per tick
        if (!Interact.use(anchorSlot, hit)) return false; // vanilla's crosshair isn't there yet
        return sent(Phase.CHARGE); // vanilla places it later this tick; CHARGE checks it appeared
    }

    /** The crosshair's block hit if a right click on it would put a block into {@code cell}, else null. */
    public static BlockHitResult crosshairInto(BlockPos cell) {
        MinecraftClient mc = mc();
        if (!(mc.crosshairTarget instanceof BlockHitResult b) || mc.crosshairTarget.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK) return null;
        BlockState s = mc.world.getBlockState(b.getBlockPos());
        BlockPos into = s.isReplaceable() ? b.getBlockPos() : b.getBlockPos().offset(b.getSide());
        if (!into.equals(cell) || isGhost(b.getBlockPos())) return null;
        if (s.isOf(Blocks.RESPAWN_ANCHOR) || s.hasBlockEntity() || s.createScreenHandlerFactory(mc.world, b.getBlockPos()) != null) return null;
        return b;
    }

    private static Phase afterCharge() {
        if (mode == Mode.SAFE || (mode == Mode.JOB && safeJob)) return Phase.SHIELD;
        return detonateAfter ? Phase.DETONATE : Phase.IDLE;
    }

    /**
     * Charges the anchor, one glowstone click per tick (two right clicks in the same instant is
     * something no finger can do). The clicks it has sent are counted, so it never clicks again
     * while the server's update for the last one is still on its way and over-charges.
     */
    private static boolean charge() {
        BlockState st = mc().world.getBlockState(anchor);
        if (!st.isOf(Blocks.RESPAWN_ANCHOR)) {
            if (++confirm <= 4) return false; // the click is handled after this; give it a few ticks
            return abort("The anchor couldn't be placed");
        }
        // blind: what you see is the spent anchor; the new one is under it on the server, uncharged,
        // and you charge it through the one you see (the server applies it to the new one)
        int have = blind ? 0 : st.get(RespawnAnchorBlock.CHARGES);
        if (chargeBase < 0) chargeBase = have;
        int done = Math.max(have, chargeBase + chargesSent);
        if (done >= charges) return chargeDone();
        if (!InvUtil.slotHas(glowSlot, Items.GLOWSTONE) || InvUtil.count(glowSlot) < charges - done) return abort("Not enough glowstone");
        BlockHitResult hit = Interact.crosshairOn(anchor, null);
        if (hit == null) return aim(Interact.bestVisiblePoint(anchor, null, jitter()));
        if (!InvUtil.canSwitch(glowSlot)) return false;
        if (!Interact.use(glowSlot, hit)) return false;
        chargesSent++;
        phaseTicks = 0;
        if (Math.max(have, chargeBase + chargesSent) >= charges) return chargeDone();
        return false; // the next charge is next tick's right click
    }

    private static boolean chargeDone() {
        boolean clicked = chargesSent > 0;
        chargesSent = 0;
        chargeBase = -1;
        return clicked ? sent(afterCharge()) : skip(afterCharge());
    }

    // ------------------------------------------------------------------ safe anchor shield

    /** Offset from the anchor towards the player: straight, or diagonal when the player stands off a corner. */
    /** The cell a safe anchor at {@code a} would put its glowstone shield in (same rule as the macro). */
    public static BlockPos shieldCellFor(BlockPos a) {
        int[] o = towardPlayer(a);
        return a.add(o[0], 0, o[1]);
    }

    private static int[] towardPlayer() { return towardPlayer(anchor); }

    private static int[] towardPlayer(BlockPos anchor) {
        Vec3d d = mc().player.getPos().subtract(Vec3d.ofCenter(anchor));
        double ax = Math.abs(d.x), az = Math.abs(d.z);
        int sx = d.x > 0 ? 1 : -1, sz = d.z > 0 ? 1 : -1;
        boolean diagonal = safe().diagonal.get() && Math.min(ax, az) > Math.max(ax, az) * 0.414 && Math.min(ax, az) > 0.8;
        if (diagonal) return new int[]{sx, sz};
        return ax > az ? new int[]{sx, 0} : new int[]{0, sz};
    }

    /**
     * The glowstone shield: the cell between you and the anchor (straight or diagonal). If that one
     * can't take a block (you're standing in it, nothing to place it against), the other cells on
     * your side are tried, so a safe anchor is never set off unshielded just because of where you stood.
     */
    private static Placements.Plan findShield() {
        int[] o = towardPlayer();
        BlockPos primary = anchor.add(o[0], 0, o[1]);
        shieldCell = primary;
        shieldCovered = false;
        ClientWorld w = mc().world;
        BlockState ps = w.getBlockState(primary);
        if (!ps.isReplaceable() && ps.isFullCube(w, primary)) {
            shieldCovered = true; // already covered by a real block
            return null;
        }
        Vec3d d = mc().player.getPos().subtract(Vec3d.ofCenter(anchor));
        int sx = d.x > 0 ? 1 : -1, sz = d.z > 0 ? 1 : -1;
        int[][] options = {o, {sx, 0}, {0, sz}, {sx, sz}};
        for (int[] opt : options) {
            BlockPos cell = anchor.add(opt[0], 0, opt[1]);
            if (opt != o && cell.equals(primary)) continue;
            if (!w.getBlockState(cell).isReplaceable() || !between(cell)) continue;
            Placements.Plan plan = Placements.plan(cell, Blocks.GLOWSTONE, anchor, false, jitter());
            if (plan != null) {
                shieldCell = cell;
                return plan;
            }
        }
        return null;
    }

    /** A block in {@code cell} would stand in the blast's way to you (it crosses the line from the anchor to your body or eyes). */
    private static boolean between(BlockPos cell) {
        ClientPlayerEntity p = mc().player;
        Vec3d from = Vec3d.ofCenter(anchor);
        net.minecraft.util.math.Box box = new net.minecraft.util.math.Box(cell);
        return box.raycast(from, p.getEyePos()).isPresent() || box.raycast(from, p.getPos().add(0, 0.9, 0)).isPresent();
    }

    private static boolean shield() {
        if (shield == null) {
            shield = findShield();
            // nowhere to put glowstone between you and it (or it's already covered): it simply
            // finishes as a normal anchor instead of stalling
            if (shield == null) {
                if (shieldCovered || !(mode == Mode.JOB && safeJob)) return skip(detonateAfter ? Phase.DETONATE : Phase.IDLE);
                return abort(null); // a bot only chose "safe" because the open blast would cost too much
            }
        }
        if (!mc().world.getBlockState(shield.cell()).isReplaceable()) return skip(detonateAfter ? Phase.DETONATE : Phase.IDLE);
        // no glowstone left, or the shield click won't land within a few ticks (someone standing in
        // the way, no clear angle): a normal anchor, right now, rather than a jammed one
        if (!InvUtil.slotHas(glowSlot, Items.GLOWSTONE) || phaseTicks > 4) {
            if (mode == Mode.JOB && safeJob) return abort(null); // bots: never the unshielded blast they turned down
            shield = null;
            shieldCell = null;
            return skip(detonateAfter ? Phase.DETONATE : Phase.IDLE);
        }
        BlockHitResult hit = shield.hit();
        if (hit == null) return aim(shield.aim());
        if (!InvUtil.canSwitch(glowSlot)) return false;
        if (!Interact.use(glowSlot, hit)) return false;
        return sent(detonateAfter ? Phase.DETONATE : Phase.IDLE);
    }

    // ------------------------------------------------------------------ detonation

    private static BlockHitResult detonateHit() {
        BlockHitResult hit = Interact.crosshairOn(anchor, null);
        if (hit == null || shieldCell == null) return hit;
        // Don't detonate through a face that points at the shield.
        BlockPos into = anchor.offset(hit.getSide());
        if (into.getX() == shieldCell.getX() && into.getZ() == shieldCell.getZ() && into.getY() == shieldCell.getY()) return null;
        return hit;
    }

    private static Vec3d detonatePoint() {
        // Prefer the top face: it's almost always visible and furthest from the shield.
        Vec3d top = Interact.facePoint(anchor, Direction.UP, jitter());
        if (Interact.canSee(anchor, Direction.UP, top)) return top;
        Direction shieldFace = null;
        if (shieldCell != null) {
            for (Direction d : Direction.values()) if (anchor.offset(d).equals(shieldCell)) shieldFace = d;
        }
        return Interact.bestVisiblePoint(anchor, shieldFace, jitter());
    }

    private static boolean detonate() {
        BlockState st = mc().world.getBlockState(anchor);
        if (!st.isOf(Blocks.RESPAWN_ANCHOR)) {
            // A stacked (air placed) anchor: between the server's updates the cell can look empty for a
            // tick or two (the old one's removal arrives before the new one's placement). Wait for it
            // instead of walking away from a charged anchor.
            if (blind && ++confirm <= Combat.pingTicks() + 8) {
                stuck = "waiting for the stacked anchor to show up";
                return false;
            }
            if (blind) return abort("The stacked anchor never showed up to blow up");
            return finish(true); // it's gone: already went off
        }
        if (!blind && st.get(RespawnAnchorBlock.CHARGES) == 0) {
            // The charge hasn't shown yet: give it a moment, then charge it again rather than clicking an
            // empty anchor (which does nothing) and leaving.
            if (++confirm <= 3) {
                stuck = "waiting for the charge to show";
                return false;
            }
            if (recharges++ >= 1) return abort("The anchor wouldn't take a charge");
            confirm = 0;
            chargesSent = 0;
            chargeBase = -1;
            phase = Phase.CHARGE;
            return false;
        }
        var held = mc().player.getInventory().getStack(triggerSlot);
        if (held.isOf(Items.GLOWSTONE) || held.isOf(Items.RESPAWN_ANCHOR)) return abort("The detonating slot holds glowstone or an anchor");
        BlockHitResult hit = detonateHit();
        if (hit == null) {
            stuck = "turning onto the anchor";
            return aim(detonatePoint());
        }
        if (mode != Mode.JOB && popGuardStops()) return abort(guardWhy);
        if (detonateGate != null && mode == Mode.JOB) {
            // crosshair already resting on the anchor: wait for the moment, then click
            if (!detonateGate.getAsBoolean() && ++gateWait <= 14) {
                phaseTicks = 0;
                aimTicks = 0; // on the anchor, waiting for the moment: not a search for an angle
                return false;
            }
            detonateGate = null;
        }
        if (!InvUtil.canSwitch(triggerSlot)) {
            stuck = InvUtil.handsBusy() ? "your hands are busy (eating or drinking)" : "another number key went in this tick";
            return false;
        }
        if (!Interact.use(triggerSlot, hit)) {
            stuck = whyNoClick(hit);
            if (!Input.aimingAt(hit.getBlockPos(), hit.getSide()) && ++useMisses >= 2) {
                // vanilla's crosshair isn't on the anchor (something in the way, often the player you're
                // fighting): turn to a face of the anchor nothing stands in front of
                Vec3d clear = clearPoint();
                if (clear != null) {
                    rotated = true;
                    Rotator.aimAt(clear);
                }
            }
            return false;
        }
        markGhost(anchor);
        return finish(true);
    }

    private static String guardWhy = "";

    /**
     * Anchor Macro's pop guard: the blast, by vanilla's maths at this moment (shields and armour
     * included), would kill you with no totem in either hand, or (on "Never pop") pop you at all.
     * Then the anchor stays charged rather than going off on you.
     */
    private static boolean popGuardStops() {
        String g = macro().popGuard.get();
        if (g.equals("Off")) return false;
        var p = mc().player;
        float dmg = ExplosionDamage.damage(p, anchor.toCenterPos(), ExplosionDamage.ANCHOR, anchor);
        float hp = ExplosionDamage.health(p);
        if (dmg < hp) return false;
        boolean totem = InvUtil.isTotem(p.getOffHandStack()) || InvUtil.isTotem(p.getInventory().getStack(triggerSlot));
        if (g.equals("Never pop")) {
            guardWhy = "Pop guard: that anchor would pop you (" + Math.round(dmg) + " damage, you have " + Math.round(hp) + ")";
            return true;
        }
        if (totem) return false;
        guardWhy = "Pop guard: that anchor would kill you with no totem in hand";
        return true;
    }

    /** What stopped the detonating click this tick, for the warning if it never goes out. */
    private static String whyNoClick(BlockHitResult hit) {
        MinecraftClient mc = mc();
        if (mc.player.isUsingItem()) return "you're using an item";
        if (Input.gameplayBlocked()) return "an inventory is open or opening";
        if (mc.interactionManager.isBreakingBlock()) return "you're mining a block";
        if (!Input.aimingAt(hit.getBlockPos(), hit.getSide())) {
            if (mc.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult e) return "your crosshair is on " + e.getEntity().getName().getString();
            return "your crosshair isn't on the anchor";
        }
        if (mc.player.getInventory().selectedSlot != triggerSlot) return "your totem slot's number key didn't go in (is it bound?)";
        return "the click was refused";
    }

    /** A point on the anchor that vanilla's crosshair would reach with nothing (no player) in front of it. */
    private static Vec3d clearPoint() {
        ClientPlayerEntity p = mc().player;
        Vec3d eye = p.getEyePos();
        Direction[] order = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (Direction d : order) {
            if (shieldCell != null && anchor.offset(d).equals(shieldCell)) continue;
            Vec3d pt = Interact.facePoint(anchor, d, false);
            if (!Interact.canSee(anchor, d, pt)) continue;
            boolean blocked = false;
            for (net.minecraft.entity.Entity e : mc().world.getEntities()) {
                if (e == p || !(e instanceof net.minecraft.entity.LivingEntity) || e.isSpectator()) continue;
                if (e.getBoundingBox().expand(e.getTargetingMargin()).raycast(eye, pt).isPresent()) {
                    blocked = true;
                    break;
                }
            }
            if (!blocked) return pt;
        }
        return null;
    }

    // ------------------------------------------------------------------ helpers

    private static boolean aim(Vec3d point) {
        if (point == null) return abort("No clear angle on the anchor");
        if (mode == Mode.NORMAL && !macro().aimAssist.get()) return abort(null);
        rotated = true;
        Rotator.aimAt(point);
        return false;
    }

    private static boolean finish(boolean ok) {
        if (triggerSlot >= 0 && mc().player != null) InvUtil.selectBack(triggerSlot); // next tick if this one already switched
        if (rotated && mode != Mode.JOB && safe().returnAim.get() && queuedAt == 0) Rotator.aimAngles(savedYaw, savedPitch);
        else Rotator.stop();
        jobAimSpeed = 0;
        phase = Phase.IDLE;
        paused = false;
        detonateGate = null;
        lastFinish = System.currentTimeMillis();
        Consumer<Boolean> cb = onDone;
        onDone = null;
        if (cb != null) cb.accept(ok);
        return false;
    }

    private static boolean abort(String reason) {
        if (reason != null) {
            Log.debug("Anchor macro stopped: {}", reason);
            warn(reason);
        }
        if (phase == Phase.IDLE) return false;
        if (mc().currentScreen != null) Rotator.stop();
        rotated = rotated && mc().currentScreen == null;
        return finish(false);
    }

    /** Stops whatever is running (used when a module is switched off). */
    public static void cancel() {
        if (phase != Phase.IDLE) abort(null);
    }

    private static void warn(String text) {
        if (mode == Mode.JOB) return; // bots (Crystal Bot...) handle their own failures silently
        if (!macro().warn.get()) return;
        long now = System.currentTimeMillis();
        if (now - lastWarn < 1500) return;
        lastWarn = now;
        WraithClient.get().notifications().warn("Anchors", text);
    }
}
