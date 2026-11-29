package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/** Small inventory queries shared by the combat modules. */
public final class InvUtil {
    private InvUtil() {}

    public static boolean isTotem(ItemStack s) { return s != null && s.isOf(Items.TOTEM_OF_UNDYING); }

    /** First hotbar slot (0-8) holding {@code item}, preferring {@code prefer} when it qualifies, or -1. */
    public static int findHotbar(Item item, int prefer) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return -1;
        PlayerInventory inv = mc.player.getInventory();
        if (prefer >= 0 && prefer < 9 && inv.getStack(prefer).isOf(item)) return prefer;
        for (int i = 0; i < 9; i++) if (inv.getStack(i).isOf(item)) return i;
        return -1;
    }

    public static int count(int slot) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || slot < 0) return 0;
        return mc.player.getInventory().getStack(slot).getCount();
    }

    public static boolean slotHas(int slot, Item item) {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.player != null && slot >= 0 && slot < 9 && mc.player.getInventory().getStack(slot).isOf(item);
    }

    /** Kept for callers: switching is always a number-key press now, sent by vanilla when it would be. */
    public static void selectNow(int slot) { select(slot); }

    private static int switchesThisTick;

    // ---- hands reservation: healing (eating, drinking, throwing pots, retreat pearls) owns the
    //      hotbar and the attack button until it's done; nothing else may switch or swing.
    private static Object lockOwner, acting;
    private static long lockUntil;

    /** Reserve your hands for {@code owner} for {@code ms} (renew it every tick while busy). */
    public static void reserve(Object owner, int ms) {
        lockOwner = owner;
        lockUntil = System.currentTimeMillis() + ms;
    }

    public static void release(Object owner) {
        if (lockOwner == owner) lockOwner = null;
    }

    /** True if someone else (not the module running right now) has your hands reserved. */
    public static boolean handsBusy() {
        return lockOwner != null && System.currentTimeMillis() < lockUntil && acting != lockOwner;
    }

    /** Run {@code r} as {@code owner}: its switches go through its own reservation. */
    public static void as(Object owner, Runnable r) {
        Object prev = acting;
        acting = owner;
        try {
            r.run();
        } finally {
            acting = prev;
        }
    }
    private static int pendingBack = -1, pendingFrom = -1;

    private static boolean packetThisTick;

    /** After each movement packet: a new click window starts. */
    /** A click queued between ticks (on a frame) owns the coming tick's switch: nothing else may switch before it's handled. */
    public static void claimSwitch() { switchesThisTick = Math.max(1, switchesThisTick); }

    public static void newTick() {
        switchesThisTick = 0;
        packetThisTick = true;
    }

    /**
     * Start of each tick: if no movement packet went out last tick (riding, or the server hasn't
     * finished loading you in), start a new window anyway so switching can never stay locked.
     */
    public static void startTick() {
        if (!packetThisTick) switchesThisTick = 0;
        packetThisTick = false;
        // the number key Wraith pressed last tick has been handled by vanilla: nothing left to undo
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mirrorTo >= 0 && Input.pending(mc.options.hotbarKeys[mirrorTo]) == 0) mirrorTo = mirrorFrom = -1;
    }

    // ---- the early view of a number-key switch (see select)
    private static int mirrorFrom = -1, mirrorTo = -1;

    /** A queued press of your number key for {@code slot} was dropped before vanilla handled it. */
    public static void onHotbarPressDropped(int slot) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (slot != mirrorTo) return;
        if (mc.player != null && mirrorFrom >= 0 && mc.player.getInventory().selectedSlot == mirrorTo) {
            mc.player.getInventory().selectedSlot = mirrorFrom; // back to what vanilla really has: the key never did anything
        }
        mirrorTo = mirrorFrom = -1;
    }

    /** One of your own number keys (for a different slot) is already queued this tick. */
    private static boolean ownPressQueued(int slot) {
        MinecraftClient mc = MinecraftClient.getInstance();
        for (int i = 0; i < 9; i++) if (i != slot && i != mirrorTo && Input.pending(mc.options.hotbarKeys[i]) > 0) return true;
        return false;
    }

    /**
     * Switch back to {@code slot} after a quick swap: right away if no number key has been
     * pressed yet this tick, otherwise first thing next tick (one switch per tick).
     */
    public static void selectBack(int slot) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || slot < 0) return;
        if (mc.player.getInventory().selectedSlot == slot) return;
        if (switchesThisTick == 0) {
            selectNow(slot);
            return;
        }
        pendingBack = slot;
        pendingFrom = mc.player.getInventory().selectedSlot;
    }

    /** Called at the start of each tick: performs a switch-back that had to wait. */
    public static void applyPending() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (pendingBack < 0 || mc.player == null) return;
        // only if nothing else has changed the slot meanwhile
        if (mc.player.getInventory().selectedSlot != pendingFrom || mc.currentScreen != null) {
            pendingBack = -1;
            return;
        }
        if (switchesThisTick > 0 || ownPressQueued(pendingBack)) return; // a number key is already queued this tick: next tick
        select(pendingBack);
        pendingBack = -1;
    }

    /**
     * Whether another hotbar switch fits in this tick for an action that has to look humanly
     * possible (vanilla handles one number-key switch before your clicks each tick).
     */
    public static boolean canSwitch(int slot) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return false;
        if (mc.player.getInventory().selectedSlot == slot) return true;
        if (handsBusy()) return false;
        // Vanilla handles every number key queued for a tick before any click, ending on the
        // highest one, so only one switch per tick can ever line up with the clicks after it.
        return switchesThisTick == 0 && !ownPressQueued(slot);
    }

    /**
     * Switches to a hotbar slot by pressing your number key for it; vanilla applies it and sends
     * the slot change itself.
     * <p>
     * The rest of this tick's logic sees the new slot straight away (vanilla handles number keys
     * before any click in the tick, so that's the slot those clicks get). It's only an early view
     * of what your key press does: if the press is ever dropped before vanilla handles it (an
     * inventory opening first), the slot goes straight back. One switch per tick, and never over
     * a number key you pressed yourself.
     */
    public static void select(int slot) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || slot < 0 || slot > 8) return;
        if (mc.player.getInventory().selectedSlot == slot) return;
        if (handsBusy()) return; // healing has your hands: no switching away from the food
        if (switchesThisTick > 0 || ownPressQueued(slot)) return; // a number key is already queued this tick
        if (!Input.hotbar(slot)) return; // held back (an inventory is opening, key unbound, spectating)
        switchesThisTick++;
        mirrorFrom = mc.player.getInventory().selectedSlot;
        mirrorTo = slot;
        mc.player.getInventory().selectedSlot = slot;
    }
}
