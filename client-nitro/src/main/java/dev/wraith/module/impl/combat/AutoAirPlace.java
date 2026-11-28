package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.combat.AnchorController;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Input;
import dev.wraith.combat.Interact;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Placements;
import dev.wraith.combat.Rotator;
import dev.wraith.combat.Totems;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.module.Triggerable;
import dev.wraith.render.Icon;
import dev.wraith.setting.KeybindSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Air place on one key, for a double anchor / double pop:
 * <ol>
 *   <li>anchor where you look, charged with glowstone;</li>
 *   <li>a double right click on it with the anchor in hand: the first click sets it off, the second
 *   lands on the anchor still drawn on your side, which the server has already blown up, so the
 *   server puts a new anchor straight into that spot (in mid-air if the blast took the floor);</li>
 *   <li>the new anchor is charged and set off, either the tick their damage immunity from the first
 *   ends (two pops) or straight away.</li>
 * </ol>
 * Steps 2 and 3 are clicks on the anchor you see, sent in order, so the server always applies them
 * to the right anchor whatever your ping: nothing waits for a server answer. All of it is your own
 * number keys and right clicks, aimed for real.
 */
public final class AutoAirPlace extends Module implements Triggerable {
    public final KeybindSetting key = add(new KeybindSetting("Key", "Press to air place and pop two anchors where you're looking", dev.wraith.keybind.Keybind.NONE));
    public final ModeSetting second = add(new ModeSetting("Second anchor",
            "Double pop: the second goes off the moment their damage immunity ends, just long enough to pop them twice (two ticks after the first when you hit them just before it). Instant: straight after the first",
            "Instant", "Instant", "Double pop"));
    public final NumberSetting clickGap = add(new NumberSetting("Click gap",
            "Time between the two clicks of the double click: two separate presses, as fast as a quick double click or butterfly click can go (30 ms is about the limit of a finger)", 32, 30, 45, 1).suffix(" ms"));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How quick the flicks between the steps are", 200, 60, 210, 5));
    public final ModeSetting popGuard = nitro(new ModeSetting("Pop guard",
            "Before your key starts a run: both blasts, by vanilla's maths, against your health. Lethal: refuse when they'd kill you with no totem in your offhand. Never pop: refuse when they'd pop you",
            "Lethal", "Off", "Lethal", "Never pop"));

    private enum Step { IDLE, PLACE1, CHARGE1, AIR, AIR_SECOND, AIR2, CHARGE2, DET2 }

    private Step step = Step.IDLE;
    private BlockPos spot;
    private int triggerSlot = -1, tick, stepTicks, det1Tick, holdTick = -1, gateWait, gate2Wait, secondWait = 10;
    private boolean requested, paused;
    // Crystal Bot's run: when its first and second blasts may go (worked out from their damage
    // immunity), and a listener told 1 and 2 as the blasts go out
    private java.util.function.BooleanSupplier gate1, gate2;
    private java.util.function.IntConsumer onBlast;
    private long requestedAt, firstClickNanos, lastActive, lastTickNanos;

    public AutoAirPlace() {
        super("Auto Air Place", "One key: anchor, then a double click that pops it and air places the next, popped too", Category.COMBAT);
        icon(Icon.AIR_ANCHOR);
        sections(Section.CRYSTAL);
    }

    @Override
    public KeybindSetting triggerKey() { return key; }

    @Override
    public void trigger() {
        requested = true;
        requestedAt = System.currentTimeMillis();
    }

    /** Running (for you, or for Crystal Bot). */
    public boolean isBusy() { return step != Step.IDLE; }

    /** When an air place last ran: Auto Totem refills straight away for a while after (you popped with an anchor in hand). */
    public long lastActive() { return step != Step.IDLE ? System.currentTimeMillis() : lastActive; }

    /** Auto Totem comes first: an air place waits while it re-totems, then carries on. */
    private static boolean totemFirst() { return WraithClient.get().modules().get(AutoTotem.class).isBusy(); }

    /**
     * Crystal Bot's double pop: an air place on {@code cell} (an anchor goes there first if it's
     * empty). Runs even with this module off (Crystal Bot drives it then). False if it can't start.
     */
    public boolean startAt(BlockPos cell) { return startAt(cell, null, null, null); }

    /**
     * Same, with Crystal Bot's timing: the first blast waits for {@code firstGate} and the second
     * for {@code secondGate} (each at most 14 ticks; null: as this module's setting says), and
     * {@code blasts} hears 1 and 2 as the two detonating clicks go out.
     */
    public boolean startAt(BlockPos cell, java.util.function.BooleanSupplier firstGate, java.util.function.BooleanSupplier secondGate,
                           java.util.function.IntConsumer blasts) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (step != Step.IDLE || p == null || AnchorController.isRunning() || totemFirst()) return false;
        if (countOf(Items.RESPAWN_ANCHOR) < 2 || countOf(Items.GLOWSTONE) < 2) return false;
        int t = triggerFor(p);
        if (t < 0) return false;
        Step first;
        if (anchorAt(cell) && !AnchorController.isGhost(cell)) first = charges(cell) > 0 ? Step.AIR : Step.CHARGE1;
        else if (Placements.free(cell, Blocks.RESPAWN_ANCHOR)) first = Step.PLACE1;
        else return false;
        spot = cell.toImmutable();
        triggerSlot = t;
        gate1 = firstGate;
        gate2 = secondGate;
        onBlast = blasts;
        gateWait = 0;
        gate2Wait = 0;
        next(first);
        return true;
    }

    private static int triggerFor(ClientPlayerEntity p) {
        int t = Totems.hotbarSlot();
        if (t < 0 || t > 8 || runItem(t)) t = p.getInventory().selectedSlot;
        if (runItem(t)) t = InvUtil.findHotbar(Items.TOTEM_OF_UNDYING, -1);
        if (t < 0) t = Combat.findSword();
        return t < 0 || runItem(t) ? -1 : t;
    }

    @Override
    protected void onDisable() { cancel(); }

    private void say(String s) { WraithClient.get().notifications().warn("Air Place", s); }

    // ------------------------------------------------------------------ helpers

    private static int slotOf(Item item) { return InvUtil.findHotbar(item, -1); }

    private static int countOf(Item item) {
        MinecraftClient mc = MinecraftClient.getInstance();
        int n = 0;
        for (int i = 0; i < 9; i++) if (mc.player.getInventory().getStack(i).isOf(item)) n += mc.player.getInventory().getStack(i).getCount();
        return n;
    }

    private static boolean runItem(int slot) {
        var st = MinecraftClient.getInstance().player.getInventory().getStack(slot);
        return st.isOf(Items.GLOWSTONE) || st.isOf(Items.RESPAWN_ANCHOR);
    }

    private static boolean anchorAt(BlockPos pos) {
        return MinecraftClient.getInstance().world.getBlockState(pos).isOf(Blocks.RESPAWN_ANCHOR);
    }

    private static int charges(BlockPos pos) {
        BlockState st = MinecraftClient.getInstance().world.getBlockState(pos);
        return st.isOf(Blocks.RESPAWN_ANCHOR) ? st.get(RespawnAnchorBlock.CHARGES) : 0;
    }

    private void aim(Vec3d pt) {
        if (pt == null) return;
        Rotator.configure(aimSpeed.tuned(), 0f, true);
        Rotator.aimAtExact(pt);
    }

    /** Your crosshair on the anchor spot (any face), or null (and the camera turns to it). */
    private BlockHitResult onSpot() {
        BlockHitResult h = Interact.crosshairOn(spot, null);
        if (h == null || !Input.aimingAt(spot, h.getSide())) {
            aim(Interact.bestVisiblePoint(spot, null, false));
            return null;
        }
        return h;
    }

    private void next(Step s) {
        step = s;
        stepTicks = 0;
    }

    private void clearBot() {
        gate1 = null;
        gate2 = null;
        onBlast = null;
    }

    public void cancel() {
        paused = false;
        if (step == Step.IDLE) return;
        clearBot();
        lastActive = System.currentTimeMillis();
        if (triggerSlot >= 0 && MinecraftClient.getInstance().player != null) InvUtil.selectBack(triggerSlot);
        Rotator.stop();
        step = Step.IDLE;
    }

    private void finish() {
        clearBot();
        lastActive = System.currentTimeMillis();
        if (triggerSlot >= 0) InvUtil.selectBack(triggerSlot);
        Rotator.stop();
        step = Step.IDLE;
    }

    // ------------------------------------------------------------------ start

    /** Why a press is still waiting (shown if it has to give up). */
    private String waitingFor = "";

    /** @return 1 started, 0 not yet (something has to finish first: try again next tick), -1 can't (and says why) */
    private int start(MinecraftClient mc, ClientPlayerEntity p) {
        if (mc.currentScreen != null) { waitingFor = "a screen to close"; return 0; }
        if (AnchorController.isRunning()) { waitingFor = "an anchor macro to finish"; return 0; }
        if (p.isUsingItem()) { waitingFor = "you to stop using an item"; return 0; }
        if (WraithClient.get().modules().get(AutoTotem.class).isBusy()) { waitingFor = "Auto Totem"; return 0; }
        if (countOf(Items.RESPAWN_ANCHOR) < 2 || countOf(Items.GLOWSTONE) < 2) {
            say("Needs 2 anchors and 2 glowstone in your hotbar");
            return -1;
        }
        int t = triggerFor(p);
        if (t < 0) {
            say("Needs something to set the last anchor off with (a totem or sword)");
            return -1;
        }
        BlockHitResult hit = Interact.crosshair();
        if (hit == null) {
            say("Look at where the anchor should go");
            return -1;
        }
        BlockPos hp = hit.getBlockPos();
        Vec3d eye = p.getEyePos();
        BlockPos cell;
        Step first;
        if (anchorAt(hp) && !AnchorController.isGhost(hp)) {
            cell = hp; // an anchor that's already there: start from it
            first = charges(hp) > 0 ? Step.AIR : Step.CHARGE1;
        } else {
            // the anchor you just set off is still drawn until the server's answer arrives (a round
            // trip): wait for it to go rather than dropping your press
            if (AnchorController.isGhost(hp)) { waitingFor = "the last anchor to clear"; return 0; }
            BlockState hs = mc.world.getBlockState(hp);
            cell = hs.isReplaceable() ? hp : hp.offset(hit.getSide());
            if (AnchorController.isGhost(cell)) { waitingFor = "the last anchor to clear"; return 0; }
            if (!Placements.free(cell, Blocks.RESPAWN_ANCHOR)) {
                say("No room for an anchor there");
                return -1;
            }
            first = Step.PLACE1;
        }
        if (Vec3d.ofCenter(cell).distanceTo(eye) > Interact.reach() - 0.25) {
            say("Too far away");
            return -1;
        }
        String guard = guardSays(p, cell);
        if (guard != null) {
            say(guard);
            return -1;
        }
        spot = cell.toImmutable();
        triggerSlot = t;
        tick = 0;
        next(first);
        return 1;
    }

    /** Why the pop guard refuses this spot, or null. Two blasts on Double pop; one on Instant (the second lands inside your own immunity). */
    private String guardSays(ClientPlayerEntity p, BlockPos cell) {
        if (popGuard.is("Off")) return null;
        float one = dev.wraith.combat.ExplosionDamage.damage(p, Vec3d.ofCenter(cell), dev.wraith.combat.ExplosionDamage.ANCHOR, cell);
        float total = second.is("Double pop") ? one * 2f : one;
        float hp = dev.wraith.combat.ExplosionDamage.health(p);
        if (total < hp) return null;
        if (popGuard.is("Never pop")) return "Pop guard: those blasts would pop you (" + Math.round(total) + " damage, you have " + Math.round(hp) + "). Step back";
        if (InvUtil.isTotem(p.getOffHandStack())) return null;
        return "Pop guard: those blasts would kill you with no totem in your offhand";
    }

    /** Your round trip in ms. */
    private static int latencyMs() {
        MinecraftClient mc = MinecraftClient.getInstance();
        var nh = mc.getNetworkHandler();
        var me = nh == null || mc.player == null ? null : nh.getPlayerListEntry(mc.player.getUuid());
        return me == null ? 50 : Math.max(0, me.getLatency());
    }

    // ------------------------------------------------------------------ run

    @Override
    protected void onPreTick() { drive(); }

    @Override
    protected void onFrame(float dt) { frame(); }

    /** One tick of the run (called by this module, or by Crystal Bot when this module is off). */
    public void drive() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.interactionManager == null) return;
        tick++;
        lastTickNanos = System.nanoTime();
        if (step == Step.AIR_SECOND) secondClick(mc);
        if (requested && isEnabled()) {
            // a press is kept (and retried every tick) while something has to finish first: an anchor
            // macro, a re-totem, the last anchor still drawn, an item in use. It never just vanishes.
            if (step != Step.IDLE) {
                requested = false;
            } else {
                int r = start(mc, p);
                if (r != 0) {
                    requested = false;
                } else if (System.currentTimeMillis() - requestedAt > 1200) {
                    requested = false;
                    say("Gave up waiting for " + waitingFor);
                }
            }
        }
        if (step == Step.IDLE) return;
        if (!p.isAlive()) {
            cancel();
            return;
        }
        if (totemFirst()) {
            paused = true; // re-toteming: hands off until it's done (its inventory may be open), then on
            return;
        }
        if (step == Step.CHARGE2 && tick <= holdTick) return; // this tick handles the double click: hands off the hotbar
        if (mc.currentScreen != null) {
            cancel();
            return;
        }
        if (paused) {
            paused = false;
            stepTicks = 0;
            if (step == Step.AIR_SECOND) next(Step.AIR2); // the first click went out before the pause: place normally now
        }
        if (step == Step.AIR && gate1 != null) {
            // charged and aimed, waiting for the moment the first blast counts in full
            if (gate1.getAsBoolean() || ++gateWait > 14) gate1 = null;
            else stepTicks = Math.min(stepTicks, 4);
        }
        int limit = step == Step.DET2 ? 18 : 8;
        if (++stepTicks > limit) {
            say("Couldn't finish (something got in the way)");
            cancel();
            return;
        }
        switch (step) {
            case PLACE1 -> place1(mc);
            case CHARGE1 -> charge1();
            case AIR, AIR_SECOND -> onSpot(); // click 1 goes out on a frame, click 2 at the tick: keep the crosshair on it
            case AIR2 -> air2();
            case CHARGE2 -> charge2();
            case DET2 -> det2();
            default -> { }
        }
    }

    private void place1(MinecraftClient mc) {
        if (anchorAt(spot)) {
            next(Step.CHARGE1);
            return;
        }
        if (!mc.world.getBlockState(spot).isReplaceable()) {
            cancel();
            return;
        }
        BlockHitResult h = AnchorController.crosshairInto(spot);
        if (h == null) {
            Placements.Plan plan = Placements.plan(spot, Blocks.RESPAWN_ANCHOR, null, false, false);
            if (plan == null) {
                cancel();
                return;
            }
            aim(plan.aim());
            h = plan.hit();
            if (h == null || !Input.aimingAt(h.getBlockPos(), h.getSide())) return;
        }
        int slot = slotOf(Items.RESPAWN_ANCHOR);
        if (slot < 0 || !InvUtil.canSwitch(slot) || !Interact.use(slot, h)) return;
        next(Step.CHARGE1);
        aim(Interact.bestVisiblePoint(spot, null, false)); // already turning to the charge click
    }

    private void charge1() {
        if (!anchorAt(spot)) {
            if (stepTicks > 4) cancel(); // the placement never showed
            return;
        }
        if (charges(spot) >= 1) {
            next(Step.AIR);
            return;
        }
        BlockHitResult h = onSpot();
        int glow = slotOf(Items.GLOWSTONE);
        if (h == null || glow < 0 || !InvUtil.canSwitch(glow) || !Interact.use(glow, h)) return;
        next(Step.AIR);
    }

    /**
     * The double click, on frames like a real finger: click 1 (sets the charged anchor off on the
     * server), then click 2 a moment later ("Click gap"), landing on the anchor you still see so the
     * server puts the new one into its spot. Two separate presses, never one doubled event.
     */
    public void frame() {
        if (step != Step.AIR) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.currentScreen != null || totemFirst() || paused) return;
        // Click 2 has to land on the anchor still drawn on your side. With a low ping the server's
        // "it blew up" comes back within a tick, so both clicks go in one tick: click 1 only early
        // enough that the next tick start is at least "Click gap" away. With 60 ms or more the old
        // anchor is still there a tick later, so click 1 can go at once.
        if (latencyMs() < 60 && System.nanoTime() - lastTickNanos > (49L - clickGap.getInt()) * 1_000_000L) return;
        if (gate1 != null && !gate1.getAsBoolean()) return; // Crystal Bot: not until their immunity is over
        if (!anchorAt(spot) || charges(spot) == 0) return;
        BlockHitResult h = Interact.crosshairOn(spot, null);
        if (h == null || !Input.aimingAt(spot, h.getSide())) return;
        int slot = slotOf(Items.RESPAWN_ANCHOR);
        if (slot < 0 || !InvUtil.canSwitch(slot) || !Interact.use(slot, h)) return; // click 1
        InvUtil.claimSwitch(); // nothing switches the hand before the tick handles it
        firstClickNanos = System.nanoTime();
        det1Tick = tick + 1;   // the tick that handles it
        AnchorController.markGhost(spot);
        step = Step.AIR_SECOND;
        gate1 = null;
        secondWait = secondWaitFor();
        if (onBlast != null) onBlast.accept(1);
    }

    /**
     * Double pop: ticks from the first blast to the second. The second has to land once their
     * damage immunity is over to count in full, and no later: if the first went off inside a window
     * that was already running (your hit just before it), that's when that window ends, which can
     * be just two ticks later (too quick for anyone to re-totem in between); if the first started
     * the window itself, it's one window later. Read off the hurt flash of whoever is closest to the
     * anchor; each of your actions lands your latency after you send it.
     */
    private int secondWaitFor() {
        MinecraftClient mc = MinecraftClient.getInstance();
        int lat = 1;
        var nh = mc.getNetworkHandler();
        var me = nh == null || mc.player == null ? null : nh.getPlayerListEntry(mc.player.getUuid());
        if (me != null) lat = Math.max(0, Math.min(20, me.getLatency() / 50));
        int full = 10 + (lat >= 3 ? 1 : 0);
        net.minecraft.entity.player.PlayerEntity victim = null;
        double best = 49;
        if (mc.world != null && spot != null) {
            Vec3d c = Vec3d.ofCenter(spot);
            for (net.minecraft.entity.player.PlayerEntity pl : mc.world.getPlayers()) {
                if (pl == mc.player || !pl.isAlive() || pl.isSpectator()) continue;
                double d = pl.squaredDistanceTo(c);
                if (d < best) {
                    best = d;
                    victim = pl;
                }
            }
        }
        if (victim == null) return 2; // nobody near it: no immunity to wait for, straight on
        // Their window ends hurtTime ticks after now, as the server counts it, less the trip their
        // flash took to reach you and the trip your click takes to get there: your latency. Read
        // between ticks, the flash's own tick has already been counted off.
        int ends = victim.hurtTime - lat + (lat >= 3 ? 1 : 0); // a tick of margin when the trip is long
        // ends >= 1: the first blast lands inside that window (it counts for its excess) and the
        // second the tick it closes; otherwise the first starts a window of its own
        return ends >= 1 ? Math.max(2, ends) : full;
    }

    /**
     * Click 2, at the start of the tick that handles click 1 (tick-accurate crosshair): it lands on
     * the anchor you still see, so the server puts the new one into its spot.
     */
    private void secondClick(MinecraftClient mc) {
        if (Input.gameplayBlocked()) {
            // the inventory opened (Auto Totem) before this tick: click 1 was thrown away with it
            AnchorController.unmarkGhost(spot);
            next(Step.AIR);
            return;
        }
        if (System.nanoTime() - firstClickNanos < clickGap.getInt() * 1_000_000L) return; // too soon for a finger: next tick
        if (!Input.aimingAt(spot, null)) {
            next(Step.AIR2); // the old one is already gone from your screen: the careful way
            return;
        }
        if (!mc.player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR)) {
            next(Step.AIR); // never a second click with anything but the anchor in hand
            return;
        }
        if (Input.use()) {
            holdTick = tick; // charging waits for the next tick
            next(Step.CHARGE2);
        }
    }

    private void air2() {
        BlockHitResult h = Interact.crosshairOn(spot, null);
        int slot = slotOf(Items.RESPAWN_ANCHOR);
        if (h == null || !Input.aimingAt(spot, h.getSide())) {
            // the server's update already cleared it: an ordinary placement into the same spot
            h = AnchorController.crosshairInto(spot);
            if (h == null) {
                aim(Interact.bestVisiblePoint(spot.down(), null, false));
                return;
            }
        }
        if (slot < 0 || !InvUtil.canSwitch(slot) || !Interact.use(slot, h)) return;
        next(Step.CHARGE2);
    }

    /** Charge the new anchor through the one you see (the server applies it to the new one). */
    private void charge2() {
        if (!anchorAt(spot)) {
            // you see nothing there: either the update cleared the old one and the new one isn't
            // shown yet, or the air place didn't take. Give it a moment.
            if (stepTicks > 6) cancel();
            return;
        }
        BlockHitResult h = onSpot();
        int glow = slotOf(Items.GLOWSTONE);
        if (h == null || glow < 0 || !InvUtil.canSwitch(glow) || !Interact.use(glow, h)) return;
        next(Step.DET2);
        aim(Interact.bestVisiblePoint(spot, null, false)); // resting on it until it's time
    }

    private void det2() {
        if (gate2 != null) {
            // Crystal Bot: the tick their immunity ends, worked out from every hit it has tracked
            if (!gate2.getAsBoolean() && ++gate2Wait <= 14) {
                if (Interact.crosshairOn(spot, null) == null) aim(Interact.bestVisiblePoint(spot, null, false));
                stepTicks = Math.min(stepTicks, 8);
                return;
            }
        } else if (second.is("Double pop")) {
            // just long enough to pop them twice (see secondWaitFor)
            if (tick - det1Tick < secondWait) {
                if (Interact.crosshairOn(spot, null) == null) aim(Interact.bestVisiblePoint(spot, null, false));
                stepTicks = Math.min(stepTicks, 8);
                return;
            }
        }
        if (!anchorAt(spot)) {
            if (stepTicks > 6) finish();
            return;
        }
        BlockHitResult h = onSpot();
        // your hotbar may have changed since this started: never detonate with glowstone or an anchor
        if (triggerSlot < 0 || triggerSlot > 8 || runItem(triggerSlot)) triggerSlot = triggerFor(MinecraftClient.getInstance().player);
        if (h == null || triggerSlot < 0 || !InvUtil.canSwitch(triggerSlot) || !Interact.use(triggerSlot, h)) return;
        AnchorController.markGhost(spot);
        java.util.function.IntConsumer heard = onBlast;
        finish();
        if (heard != null) heard.accept(2);
    }

    @Override
    public String getSuffix() { return second.is("Double pop") ? "Double pop" : "Instant"; }

    @Override
    public void onWorldChange() {
        paused = false;
        clearBot();
        step = Step.IDLE;
    }
}
