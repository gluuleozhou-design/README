package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.combat.AnchorController;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Totems;
import dev.wraith.mixin.HandledScreenAccessor;
import dev.wraith.mixin.MouseAccessor;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.Window;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Re-totems the way a player does, at speed, with your own keys:
 * <ul>
 *   <li>Offhand gone and a totem in your totem slot: your totem slot's number key, then your
 *   offhand (swap hands) key, and back to the slot you were on the next tick. No inventory.</li>
 *   <li>Otherwise (and to refill your totem slot): your inventory key opens your inventory, the
 *   cursor glides to a spare totem, your offhand key (or your totem slot's number key) moves it,
 *   and your inventory key closes it again.</li>
 * </ul>
 * Reaction sets how long after a pop it starts.
 * <p>
 * Nothing disturbs a run: while it's working your clicks and keys in that inventory are held
 * back for the fraction of a second it takes, so nothing can get mixed up. Every click waits
 * until it's one a player could make (inventory open and settled, not sprinting, one click per
 * tick), and if the inventory is closed for any reason the run stops on the spot: no click is
 * ever sent with the inventory closed.
 * <p>
 * Double hand: when you run out of spare totems (or, optionally, when danger is near) it
 * selects your hotbar totem so both hands hold one.
 */
public final class AutoTotem extends Module {
    public final NumberSetting reaction = add(new NumberSetting("Reaction", "How long after a pop (or a missing totem) Auto Totem starts. 100 = as fast as a person can react", 110, 100, 500, 5).suffix(" ms"));
    public final NumberSetting variation = add(new NumberSetting("Variation", "Each reaction is up to this much faster or slower, at random (0 = always exactly Reaction)", 15, 0, 200, 5).suffix(" ms"));
    public final BooleanSetting fromHotbarSwap = add(new BooleanSetting("Offhand from totem slot",
            "Offhand gone and a totem in your totem slot: press that slot's number key, then your offhand key (no inventory, the fastest re-totem), and go back to your slot. The totem slot is refilled from your inventory after", true));
    public final NumberSetting slot = add(new NumberSetting("Totem slot", "Hotbar slot for your hotbar totem (0 = learn it automatically)", 0, 0, 9, 1));
    public final BooleanSetting offhand = add(new BooleanSetting("Refill offhand", "Keep a totem in your offhand", true));
    public final BooleanSetting hotbar = add(new BooleanSetting("Refill hotbar", "Keep a totem in your totem slot", true));
    public final ModeSetting priority = add(new ModeSetting("Priority", "Which one is filled first when both need a totem", "Offhand", "Offhand", "Hotbar"));
    public final ModeSetting trigger = add(new ModeSetting("Trigger", "After pops only, or whenever a totem is missing", "Always", "Always", "After pops"));
    public final ModeSetting style = add(new ModeSetting("Refill style",
            "Instant: refill whatever pops. Save for double hand: if your hotbar totem pops while the offhand one is still there, leave it (more time to fight); once both are gone, refill both and switch to the hotbar totem so you're double handed",
            "Instant", "Instant", "Save for double hand"));
    public final BooleanSetting replaceOffhand = add(new BooleanSetting("Replace offhand item", "Swap out a non-totem item in your offhand", true));
    public final BooleanSetting replaceSlot = add(new BooleanSetting("Replace totem slot item", "Swap out a non-totem item in your totem slot", true));
    public final BooleanSetting fromHotbar = add(new BooleanSetting("Take from hotbar", "Also use totems in other hotbar slots", false));

    public final NumberSetting glideMin = add(new NumberSetting("Glide min", "Fastest cursor move to a totem", 40, 30, 300, 5).suffix(" ms"));
    public final NumberSetting glideMax = add(new NumberSetting("Glide max", "Slowest cursor move to a totem", 60, 30, 300, 5).suffix(" ms"));
    public final NumberSetting hoverMin = add(new NumberSetting("Hover min", "Shortest pause on a totem before swapping", 10, 10, 200, 5).suffix(" ms"));
    public final NumberSetting hoverMax = add(new NumberSetting("Hover max", "Longest pause on a totem before swapping", 25, 10, 200, 5).suffix(" ms"));
    public final NumberSetting closeMin = add(new NumberSetting("Close min", "Shortest wait before closing the inventory", 35, 30, 300, 5).suffix(" ms"));
    public final NumberSetting closeMax = add(new NumberSetting("Close max", "Longest wait before closing the inventory", 50, 30, 300, 5).suffix(" ms"));
    public final ModeSetting pick = add(new ModeSetting("Totem choice", "Pick a random spare totem or the one nearest the cursor", "Random", "Random", "Nearest"));
    public final NumberSetting hurry = add(new NumberSetting("Hurry below", "Halve every delay when your health is at or below this", 10, 0, 20, 1).suffix(" HP"));

    public final ModeSetting doubleHand = add(new ModeSetting("Double hand",
            "Select your hotbar totem when you're out of spares, or also whenever danger is close", "When out", "Off", "When out", "On danger"));
    public final NumberSetting dangerHealth = add(new NumberSetting("Danger health", "Health that counts as danger", 8, 1, 20, 1).suffix(" HP")
            .visibleWhen(() -> doubleHand.is("On danger")));
    public final NumberSetting dangerRange = add(new NumberSetting("Danger range", "Crystals or charged anchors this close count as danger", 6, 2, 12, 0.5).suffix(" blocks")
            .visibleWhen(() -> doubleHand.is("On danger")));
    public final BooleanSetting switchOnPop = add(new BooleanSetting("Switch on pop", "Select your hotbar totem the moment your offhand totem pops", true));
    public final BooleanSetting blastAware = nitro(new BooleanSetting("Blast-aware danger",
            "Danger is a crystal or charged anchor whose blast, by vanilla's maths, would take you to your last heart (plus the model's own read). Off: any crystal or charged anchor in range counts", true));
    public final NumberSetting lowStock = nitro(new NumberSetting("Warn at", "Tell you once when your totems drop to this many (0 = off)", 3, 0, 10, 1).suffix(" totems"));

    private enum Step { IDLE, REACT, SWAPPED, OPENING, GLIDE, HOVER, NEXT, CLOSE }

    private Step step = Step.IDLE;
    private long deadline, glideStart, popAt, runStart, userClosedAt, lastWarn, lastDoubleHand, waitSince, hoverSince;
    private int glideDur, picks;
    /** After an offhand-from-totem-slot swap: that slot is empty now, so refill it (even in Save for double hand). */
    private boolean refillSlotAfterSwap;
    /** The follow-up refill right after a swap doesn't wait for another reaction. */
    private boolean skipReaction;
    private boolean openedByUs, wasInDanger, wasOut;
    private int targetInv = -1, button = -1;
    private double fromX, fromY, toX, toY, bulge, lastSetX = Double.NaN, lastSetY;

    public AutoTotem() {
        super("Auto Totem", "Opens your inventory and re-totems like a player, at speed", Category.COMBAT);
        icon(Icon.TOTEM);
        sections(Section.CRYSTAL, Section.NETH_POT, Section.SWORD, Section.MACE);
        inline(reaction);
    }

    public boolean isBusy() { return isEnabled() && step != Step.IDLE; }

    /** While a run is clicking in the inventory, the player's own input there is held back. */
    public boolean blocksInput() {
        return isEnabled() && step != Step.IDLE && step != Step.REACT
                && MinecraftClient.getInstance().currentScreen instanceof InventoryScreen;
    }

    @Override
    protected void onDisable() {
        if (step != Step.IDLE && openedByUs && MinecraftClient.getInstance().currentScreen instanceof InventoryScreen) closeByKey(MinecraftClient.getInstance());
        reset();
        refillSlotAfterSwap = skipReaction = false;
    }

    private void reset() {
        step = Step.IDLE;
        hoverSince = 0;
        waitSince = 0;
        targetInv = -1;
        button = -1;
        openedByUs = false;
        picks = 0;
        lastSetX = Double.NaN;
    }

    // ------------------------------------------------------------------ timing

    private static int between(NumberSetting a, NumberSetting b) {
        int lo = Math.min(a.getInt(), b.getInt()), hi = Math.max(a.getInt(), b.getInt());
        return lo + ThreadLocalRandom.current().nextInt(hi - lo + 1);
    }

    /** When to start after a pop: Reaction, give or take Variation (halved when you're low). */
    private long reactDelay() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        double k = hurrying(p) ? 0.5 : 1.0;
        int v = variation.getInt();
        int ms = Math.max(0, reaction.tunedInt() + (v > 0 ? ThreadLocalRandom.current().nextInt(-v, v + 1) : 0));
        // never quicker than a person can react, whatever Variation and Hurry do to it
        return System.currentTimeMillis() + Math.max(HoverTotem.REACTION_FLOOR_MS, Math.round(ms * k));
    }

    /** Low (Hurry below), or the model reads that the next blast or hit could finish you. */
    private boolean hurrying(ClientPlayerEntity p) {
        if (p == null) return false;
        if (p.getHealth() + p.getAbsorptionAmount() <= hurry.tunedD()) return true;
        return dev.wraith.model.Sense.active() && dev.wraith.model.Sense.intent() == dev.wraith.model.Intent.SURVIVE;
    }

    private long delay(NumberSetting a, NumberSetting b) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        double k = hurrying(p) ? 0.5 : 1.0;
        // a pause on the totem before the press is at least 10 ms, closing after it at least 30 ms
        // (two different keys from two fingers are never the same instant)
        long floor = a == closeMin ? 30 : 10;
        return System.currentTimeMillis() + Math.max(floor, Math.round(between(a, b) * k));
    }

    // ------------------------------------------------------------------ what's needed

    private boolean needOff() { return offhand.get() && Totems.offhandNeeds(replaceOffhand.get()); }

    private boolean needHot() {
        if (!hotbar.get() || !Totems.hotbarNeeds(replaceSlot.get())) {
            refillSlotAfterSwap = false; // filled again
            return false;
        }
        if (refillSlotAfterSwap) return true; // emptied by our own swap into the offhand, not by a pop
        if (style.is("Save for double hand")) {
            ClientPlayerEntity p = MinecraftClient.getInstance().player;
            // offhand still holds one: you have time, so don't stop to refill the hotbar yet. Not
            // around an air place: you pop it with the anchor in hand, not your hotbar totem, so the
            // hotbar totem is refilled straight away then.
            boolean airPlacing = System.currentTimeMillis() - WraithClient.get().modules().get(AutoAirPlace.class).lastActive() < 3000;
            if (p != null && InvUtil.isTotem(p.getOffHandStack()) && !doubleHandRun && !airPlacing) return false;
        }
        return true;
    }

    private boolean wants() {
        if (!needOff() && !needHot()) return false;
        if (trigger.is("After pops") && System.currentTimeMillis() - popAt > 4000) return false;
        return !Totems.spares(fromHotbar.get()).isEmpty();
    }

    private int nextButton() {
        boolean off = needOff(), hot = needHot();
        if (priority.is("Offhand")) return off ? 40 : hot ? Totems.hotbarSlot() : -1;
        return hot ? Totems.hotbarSlot() : off ? 40 : -1;
    }

    // ------------------------------------------------------------------ double hand

    private boolean doubleHandPending;

    @Override
    protected void onTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (doubleHandPending && p != null && mc.currentScreen == null) {
            int hot = Totems.hotbarSlot();
            if (hot >= 0 && InvUtil.isTotem(p.getInventory().getStack(hot)) && InvUtil.canSwitch(hot)) InvUtil.select(hot);
            doubleHandPending = false;
        }
        if (p != null) watchStock(p);
        if (p == null || doubleHand.is("Off") || mc.currentScreen != null) return;
        int hot = Totems.hotbarSlot();
        if (hot < 0 || !InvUtil.isTotem(p.getInventory().getStack(hot))) hot = InvUtil.findHotbar(net.minecraft.item.Items.TOTEM_OF_UNDYING, -1);
        if (hot < 0) return;
        boolean out = !InvUtil.isTotem(p.getOffHandStack()) && Totems.spares(fromHotbar.get()).isEmpty();
        boolean danger = doubleHand.is("On danger") && danger(p);
        long now = System.currentTimeMillis();
        // Switch once when the condition starts, so you can still scroll away afterwards.
        if ((out && !wasOut) || (danger && !wasInDanger)) {
            if (p.getInventory().selectedSlot != hot && now - lastDoubleHand > 400 && !AnchorController.isRunning()
                    && !WraithClient.get().modules().get(AutoAirPlace.class).isBusy()) {
                InvUtil.select(hot);
                lastDoubleHand = now;
            }
        }
        wasOut = out;
        wasInDanger = danger;
    }

    /**
     * Danger means something nearby could actually pop you: low health, the model reading SURVIVE,
     * the model's own estimate of the next blast or hit (it sees charged weapons and falls as well
     * as crystals and anchors), or a crystal or charged anchor whose blast, by vanilla's maths,
     * would take you to your last heart. Anchors only count when they can do that, not merely by
     * being there.
     */
    private boolean danger(ClientPlayerEntity p) {
        float hp = dev.wraith.combat.ExplosionDamage.health(p);
        if (p.getHealth() + p.getAbsorptionAmount() <= dangerHealth.tunedD()) return true;
        if (dev.wraith.model.Sense.active() && dev.wraith.model.Sense.intent() == dev.wraith.model.Intent.SURVIVE) return true;
        if (blastAware.get() && dev.wraith.model.Sense.threat() >= hp - 1f) return true;
        double r = dangerRange.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        net.minecraft.util.math.Box box = p.getBoundingBox().expand(r);
        for (EndCrystalEntity e : mc.world.getEntitiesByClass(EndCrystalEntity.class, box, Entity::isAlive)) {
            if (e.squaredDistanceTo(p) > r * r) continue;
            if (!blastAware.get()) return true;
            float dmg = dev.wraith.combat.ExplosionDamage.damage(p, e.getPos(), dev.wraith.combat.ExplosionDamage.CRYSTAL, null);
            if (dmg >= hp - 1f) return true;
        }
        if (anchorScanAt-- <= 0) { // the block scan is the expensive part: every few ticks is plenty
            anchorScanAt = 4;
            anchors.clear();
            BlockPos c = p.getBlockPos();
            int ri = (int) Math.ceil(r);
            for (int x = -ri; x <= ri; x++) {
                for (int y = -2; y <= 2; y++) {
                    for (int z = -ri; z <= ri; z++) {
                        BlockPos b = c.add(x, y, z);
                        var st = mc.world.getBlockState(b);
                        if (st.isOf(Blocks.RESPAWN_ANCHOR) && st.get(RespawnAnchorBlock.CHARGES) > 0) anchors.add(b.toImmutable());
                    }
                }
            }
        }
        for (BlockPos b : anchors) {
            if (b.getSquaredDistance(p.getPos()) > r * r) continue;
            var st = mc.world.getBlockState(b);
            if (!st.isOf(Blocks.RESPAWN_ANCHOR) || st.get(RespawnAnchorBlock.CHARGES) <= 0) continue;
            if (!blastAware.get()) return true;
            float dmg = dev.wraith.combat.ExplosionDamage.damage(p, b.toCenterPos(), dev.wraith.combat.ExplosionDamage.ANCHOR, b);
            if (dmg >= hp - 1f) return true;
        }
        return false;
    }

    private final java.util.ArrayList<BlockPos> anchors = new java.util.ArrayList<>();
    private int anchorScanAt;

    // ------------------------------------------------------------------ stock and timing feedback

    private int lastStock = -1;
    private boolean lowWarned;
    private long poppedOffhandAt;
    private boolean sawOffhandEmpty;
    private int lastRetotemMs = -1;
    private double avgRetotemMs = -1;

    /** Every totem you carry: offhand, hotbar and inventory. */
    public static int totemCount(ClientPlayerEntity p) {
        int n = InvUtil.isTotem(p.getOffHandStack()) ? p.getOffHandStack().getCount() : 0;
        for (int i = 0; i < 36; i++) {
            var st = p.getInventory().getStack(i);
            if (InvUtil.isTotem(st)) n += st.getCount();
        }
        return n;
    }

    /** How long the last re-totem took, pop to totem back in your offhand (-1 = none yet). */
    public int lastRetotemMs() { return lastRetotemMs; }

    /** A running average of the same (-1 = none yet). */
    public int avgRetotemMs() { return avgRetotemMs < 0 ? -1 : (int) Math.round(avgRetotemMs); }

    private void watchStock(ClientPlayerEntity p) {
        int n = totemCount(p);
        int warnAt = lowStock.getInt();
        if (n > warnAt) lowWarned = false;
        else if (!lowWarned && n > 0 && warnAt > 0 && lastStock > n) {
            lowWarned = true;
            WraithClient.get().notifications().warn("Auto Totem", n == 1 ? "Last totem" : n + " totems left");
        }
        lastStock = n;
        // The pop packet arrives before the inventory update, so the old totem is still showing:
        // wait to see the offhand empty, then time until a totem is back in it.
        if (poppedOffhandAt > 0 && !InvUtil.isTotem(p.getOffHandStack())) sawOffhandEmpty = true;
        if (poppedOffhandAt > 0 && sawOffhandEmpty && InvUtil.isTotem(p.getOffHandStack())) {
            sawOffhandEmpty = false;
            lastRetotemMs = (int) (System.currentTimeMillis() - poppedOffhandAt);
            avgRetotemMs = avgRetotemMs < 0 ? lastRetotemMs : avgRetotemMs * 0.7 + lastRetotemMs * 0.3;
            poppedOffhandAt = 0;
        } else if (poppedOffhandAt > 0 && System.currentTimeMillis() - poppedOffhandAt > 5000) {
            poppedOffhandAt = 0; // never re-totemed (out, or turned off): don't count it
            sawOffhandEmpty = false;
        }
    }

    // ------------------------------------------------------------------ main loop

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || !p.isAlive() || p.isCreative()) {
            reset();
            return;
        }
        long now = System.currentTimeMillis();
        boolean inInv = mc.currentScreen instanceof InventoryScreen;
        if (mc.currentScreen != null && !inInv) {
            if (step != Step.IDLE) reset(); // a chest or menu took over
            return;
        }
        if (step != Step.IDLE && step != Step.REACT && step != Step.SWAPPED && step != Step.OPENING && !inInv) {
            reset(); // the inventory closed: stop right here, never click with it closed
            userClosedAt = now;
            return;
        }
        if (step != Step.IDLE && step != Step.REACT && step != Step.SWAPPED && now - runStart > 1500) {
            finishRun(); // watchdog: never hang
            return;
        }
        switch (step) {
            case IDLE -> {
                if (now - userClosedAt < 600) return;
                if (!wants()) {
                    if ((needOff() || needHot()) && Totems.spares(fromHotbar.get()).isEmpty()) warnOut();
                    return;
                }
                step = Step.REACT;
                deadline = skipReaction ? now : reactDelay();
                skipReaction = false;
            }
            case REACT -> {
                if (!wants()) {
                    reset();
                    return;
                }
                if (now < deadline) return;
                // (Air Place pauses for you by itself); a cart run is a few ticks, like an anchor
                boolean anchorBusy = AnchorController.blocksInventory() || dev.wraith.combat.Carts.busy();
                if (anchorBusy || WraithClient.get().modules().get(PotRefill.class).isBusy() || dev.wraith.combat.HotbarStock.anyBusy()
                        || WraithClient.get().modules().get(AutoPearlCrystal.class).isBusy()) {
                    // Opening the inventory would break the anchor off half-way, so it gets a moment
                    // to finish (3 ticks is a whole anchor), but a totem is never kept waiting longer:
                    // after that the anchor is dropped and the re-totem goes ahead.
                    if (waitSince == 0) waitSince = now;
                    if (anchorBusy && now - waitSince > 200) {
                        AnchorController.cancel(); // (a cart run stops by itself when the inventory opens)
                        // their switch back to your slot goes out next tick: open the inventory after it
                        deadline = now + 60;
                        return;
                    } else {
                        deadline = now + 15;
                        return;
                    }
                }
                waitSince = 0;
                runStart = now;
                picks = 0;
                doubleHandRun = style.is("Save for double hand") && !InvUtil.isTotem(p.getOffHandStack())
                        && Totems.hotbarNeeds(replaceSlot.get());
                if (p.isUsingItem()) {
                    deadline = now + 15; // let the bite/drink finish or be released first
                    return;
                }
                if (!inInv && hotbarSwap(p, now)) return; // offhand from your totem slot: no inventory needed
                if (inInv) {
                    openedByUs = false;
                    beginPick();
                } else {
                    // press your inventory key: vanilla opens the inventory itself
                    if (!dev.wraith.combat.Input.openInventory()) {
                        warnOnce("Bind an inventory key so Auto Totem can open your inventory");
                        reset();
                        return;
                    }
                    openedByUs = true;
                    step = Step.OPENING;
                    deadline = now + 400; // give up if it never opens
                }
            }
            case SWAPPED -> {
                // the server swaps when it gets your offhand key: wait to see the totem arrive
                if (InvUtil.isTotem(p.getOffHandStack()) || now > deadline) {
                    refillSlotAfterSwap = InvUtil.isTotem(p.getOffHandStack()) && hotbar.get();
                    skipReaction = true; // refilling the slot it came from follows straight on
                    reset();
                }
            }
            case OPENING -> {
                if (inInv) beginPick();
                else if (now > deadline) reset();
            }
            case GLIDE -> {
                float t = glideDur <= 0 ? 1f : Math.min(1f, (now - glideStart) / (float) glideDur);
                double e = t * t * (3 - 2 * t);
                double dx = toX - fromX, dy = toY - fromY;
                double len = Math.max(1e-3, Math.hypot(dx, dy));
                double arc = Math.sin(Math.PI * e) * bulge;
                setCursor(fromX + dx * e - dy / len * arc, fromY + dy * e + dx / len * arc);
                if (t >= 1f) {
                    step = Step.HOVER;
                    deadline = delay(hoverMin, hoverMax);
                }
            }
            case HOVER -> {
                if (hoverSince == 0) hoverSince = now;
                if (now - hoverSince > 400) {
                    // the cursor never settled on that totem (or the click wouldn't go): pick again rather than hang
                    hoverSince = 0;
                    if (++picks <= 4 && wants()) beginPick();
                    else finishRun();
                    return;
                }
                if (now < deadline || !dev.wraith.combat.InventoryGate.safeToClick()) return;
                if (!p.playerScreenHandler.getCursorStack().isEmpty()) {
                    deadline = now + 20; // something is on the cursor: wait for it to be put down
                    return;
                }
                int r = swap();
                if (r == 0) return; // hovering it first
                hoverSince = 0;
                if (r < 0) {
                    // The totem moved: choose again.
                    if (++picks <= 4 && wants()) beginPick();
                    else finishRun();
                    return;
                }
                if (wants() && nextButton() >= 0) {
                    step = Step.NEXT;
                    deadline = delay(hoverMin, hoverMax) + 10;
                } else {
                    step = Step.CLOSE;
                    deadline = delay(closeMin, closeMax);
                }
            }
            case NEXT -> {
                if (now >= deadline) beginPick();
            }
            case CLOSE -> {
                if (now < deadline || !dev.wraith.combat.InventoryGate.safeToClose()) return;
                finishRun();
            }
        }
    }

    /**
     * Offhand from your totem slot: that slot's number key and your offhand key in the same tick
     * (vanilla handles number keys first, so the swap uses the totem), then back to the slot you
     * were on the next tick. @return true if it went (or is waiting for the number key).
     */
    private boolean hotbarSwap(ClientPlayerEntity p, long now) {
        if (!fromHotbarSwap.get() || !needOff()) return false;
        int hot = Totems.hotbarSlot();
        if (hot < 0 || hot > 8 || !InvUtil.isTotem(p.getInventory().getStack(hot))) return false;
        if (dev.wraith.combat.Keys.bound(MinecraftClient.getInstance().options.swapHandsKey) == null) return false; // no offhand key: the inventory way
        int was = p.getInventory().selectedSlot;
        if (was != hot) {
            if (!InvUtil.canSwitch(hot)) {
                deadline = now + 10; // a number key already went in this tick: next one
                return true;
            }
            InvUtil.select(hot);
            if (p.getInventory().selectedSlot != hot) {
                deadline = now + 10;
                return true;
            }
        }
        if (!dev.wraith.combat.Input.swapHands()) {
            if (was != hot) InvUtil.selectBack(was);
            return false;
        }
        if (was != hot) InvUtil.selectBack(was); // next tick: the swap goes out first
        step = Step.SWAPPED;
        deadline = now + 300 + dev.wraith.combat.Combat.pingTicks() * 50L;
        return true;
    }

    /** Set when a run starts with both totems gone, in Save for double hand mode. */
    private boolean doubleHandRun;

    private void finishRun() {
        if (doubleHandRun) {
            doubleHandPending = true; // hotbar totem into your hand once the inventory is closed
            doubleHandRun = false;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        if (openedByUs && mc.currentScreen instanceof InventoryScreen) closeByKey(mc);
        reset();
    }

    private void beginPick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        button = nextButton();
        List<Integer> spares = Totems.spares(fromHotbar.get());
        if (button < 0 || spares.isEmpty()) {
            step = Step.CLOSE;
            deadline = delay(closeMin, closeMax);
            return;
        }
        boolean visible = mc.currentScreen instanceof InventoryScreen;
        double[] cur = visible ? cursorGui() : null;
        targetInv = spares.get(ThreadLocalRandom.current().nextInt(spares.size()));
        if (pick.is("Nearest") && cur != null) {
            double best = Double.MAX_VALUE;
            for (int inv : spares) {
                double[] c = slotCentre(inv);
                if (c == null) continue;
                double d = Math.hypot(c[0] - cur[0], c[1] - cur[1]);
                if (d < best) {
                    best = d;
                    targetInv = inv;
                }
            }
        }
        double[] to = visible ? slotCentre(targetInv) : null;
        if (to == null) {
            step = Step.HOVER;
            deadline = delay(hoverMin, hoverMax);
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        fromX = cur[0];
        fromY = cur[1];
        toX = to[0] + r.nextDouble(-3.5, 3.5);
        toY = to[1] + r.nextDouble(-3.5, 3.5);
        double dist = Math.hypot(toX - fromX, toY - fromY);
        bulge = r.nextDouble(-0.12, 0.12) * dist;
        glideDur = Math.max(30, (int) (between(glideMin, glideMax) * (0.6 + Math.min(1.0, dist / 120.0) * 0.4))); // a cursor never teleports
        glideStart = System.currentTimeMillis();
        step = Step.GLIDE;
    }

    /** @return 1 = pressed, 0 = not yet (re-hovering), -1 = the chosen totem isn't there any more */
    private int swap() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || targetInv < 0) return -1;
        button = nextButton();
        if (button < 0) return 1; // nothing left to do
        if (!InvUtil.isTotem(p.getInventory().getStack(targetInv))) return -1;
        if (!(mc.currentScreen instanceof InventoryScreen screen)) return 0; // closed: never click
        // The press only does anything with the cursor really over the totem, like for you.
        Slot hovered = ((HandledScreenAccessor) screen).wraith$getFocusedSlot();
        if (hovered == null || hovered.id != Totems.screenSlot(targetInv)) {
            double[] c = slotCentre(targetInv);
            if (c != null) setCursor(c[0], c[1]);
            return 0;
        }
        var key = button == 40 ? mc.options.swapHandsKey : mc.options.hotbarKeys[button];
        if (!dev.wraith.combat.Input.inScreen(key)) return 0;
        dev.wraith.combat.InventoryGate.clicked();
        return 1;
    }

    /** Close with your inventory key (or Escape if it isn't bound), exactly like closing it yourself. */
    public static void closeByKey(MinecraftClient mc) {
        if (mc.currentScreen == null) return;
        // Vanilla only closes the inventory with the inventory key when it's a keyboard key (one on
        // a mouse button doesn't close it): then Escape, like you'd do. Both are real key presses.
        var key = dev.wraith.combat.Keys.bound(mc.options.inventoryKey);
        boolean keyCloses = key != null && key.getCategory() != net.minecraft.client.util.InputUtil.Type.MOUSE;
        if (!keyCloses || !dev.wraith.combat.Input.inScreen(mc.options.inventoryKey)) dev.wraith.combat.Input.escape();
    }

    private long lastNote;

    private void warnOnce(String s) {
        long now = System.currentTimeMillis();
        if (now - lastNote < 15000) return;
        lastNote = now;
        WraithClient.get().notifications().warn("Auto Totem", s);
    }

    // ------------------------------------------------------------------ cursor

    private static double[] cursorGui() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Window w = mc.getWindow();
        return new double[]{mc.mouse.getX() * w.getScaledWidth() / w.getWidth(), mc.mouse.getY() * w.getScaledHeight() / w.getHeight()};
    }

    private static double[] slotCentre(int invIndex) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!(mc.currentScreen instanceof InventoryScreen screen) || mc.player == null) return null;
        Slot s = mc.player.playerScreenHandler.getSlot(Totems.screenSlot(invIndex));
        HandledScreenAccessor a = (HandledScreenAccessor) screen;
        return new double[]{a.wraith$getX() + s.x + 8, a.wraith$getY() + s.y + 8};
    }

    private void setCursor(double gx, double gy) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Window w = mc.getWindow();
        double px = gx * w.getWidth() / w.getScaledWidth(), py = gy * w.getHeight() / w.getScaledHeight();
        GLFW.glfwSetCursorPos(w.getHandle(), px, py);
        ((MouseAccessor) mc.mouse).wraith$setX(px);
        ((MouseAccessor) mc.mouse).wraith$setY(py);
        lastSetX = px;
        lastSetY = py;
    }

    // ------------------------------------------------------------------ pops

    /** Server reported a totem pop for us (before the inventory update arrives). */
    public void onTotemPop() {
        if (!isEnabled()) return;
        popAt = System.currentTimeMillis();
        if (Totems.offhandJustPopped()) {
            poppedOffhandAt = popAt;
            sawOffhandEmpty = false;
        }
        if (switchOnPop.get() && Totems.offhandJustPopped()) HoverTotem.schedulePopSwitch(); // a human reaction later, not the same instant
    }

    private void warnOut() {
        long now = System.currentTimeMillis();
        if (now - lastWarn < 15000) return;
        lastWarn = now;
        WraithClient.get().notifications().warn("Auto Totem", "No spare totems left");
    }

    @Override
    public String getSuffix() {
        if (step != Step.IDLE) return "Toteming";
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p == null ? reaction.tunedInt() + "ms" : String.valueOf(totemCount(p));
    }

    @Override
    public void onWorldChange() {
        reset();
        anchors.clear();
        lastStock = -1;
        poppedOffhandAt = 0;
        refillSlotAfterSwap = skipReaction = false;
    }
}
