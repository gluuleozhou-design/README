package dev.wraith.combat;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.combat.AutoTotem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Keeps items in your hotbar the way you'd do it: when one is missing from the hotbar it presses
 * your inventory key, glides the cursor onto a stack in your inventory, presses the number key of
 * the slot it belongs in (your chosen slot, or an empty one), and closes the inventory with your
 * inventory key. Each click waits until the inventory is open and settled, one per tick; it
 * stops the moment the inventory closes. Only one refill runs at a time, whichever module asks.
 */
public final class HotbarStock {
    /** Something to keep in the hotbar. {@code slot}: 0-8, or -1 for any empty slot. */
    public record Need(String name, Predicate<ItemStack> item, int slot) {}

    private enum Step { IDLE, OPENING, GLIDE, PRESS, CLOSE }

    private static HotbarStock running; // one run at a time, whoever asks

    private Step step = Step.IDLE;
    private boolean opened;
    private long next, runStart;
    private int from = -1, to = -1;
    private Need need;
    private final Cursor cursor = new Cursor();

    public boolean busy() { return step != Step.IDLE; }

    /** While it's clicking in an inventory it opened, your own clicks and keys there are held back. */
    public boolean blocksInput() {
        return busy() && opened && MinecraftClient.getInstance().currentScreen instanceof InventoryScreen;
    }

    /** True while any refill is running (other macros wait). */
    public static boolean anyBusy() { return running != null && running.busy(); }

    private static long gap() { return System.currentTimeMillis() + 30 + ThreadLocalRandom.current().nextInt(31); }

    private static boolean inHotbar(PlayerInventory inv, Predicate<ItemStack> item) {
        for (int i = 0; i < 9; i++) if (item.test(inv.getStack(i))) return true;
        return false;
    }

    private static int source(PlayerInventory inv, Predicate<ItemStack> item) {
        for (int i = 9; i < 36; i++) if (item.test(inv.getStack(i))) return i; // main inventory index = its screen slot id
        return -1;
    }

    /** Where it goes: your chosen slot, else the first empty one, else -1. */
    private static int target(PlayerInventory inv, Need n) {
        if (n.slot() >= 0 && n.slot() < 9) return n.slot();
        for (int i = 0; i < 9; i++) if (inv.getStack(i).isEmpty()) return i;
        return -1;
    }

    /** What's missing right now (with somewhere to come from and go to), or null. */
    public static Need missing(PlayerInventory inv, List<Need> needs) {
        for (Need n : needs) {
            if (n.item() == null || inHotbar(inv, n.item())) continue;
            if (source(inv, n.item()) >= 0 && target(inv, n) >= 0) return n;
        }
        return null;
    }

    private void stop(MinecraftClient mc) {
        if (opened && mc.currentScreen instanceof InventoryScreen) AutoTotem.closeByKey(mc);
        opened = false;
        step = Step.IDLE;
        need = null;
        if (running == this) running = null;
    }

    /**
     * Every frame. {@code allowed}: whether a refill may start now (nothing else is using your
     * hands or the hotbar).
     */
    public void frame(List<Need> needs, boolean allowed) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || p.isCreative()) return;
        PlayerInventory inv = p.getInventory();
        long now = System.currentTimeMillis();
        boolean inInv = mc.currentScreen instanceof InventoryScreen;
        if (step != Step.IDLE) {
            if (mc.currentScreen != null && !inInv) {
                stop(mc); // a chest or menu took over
                return;
            }
            if (step != Step.OPENING && !inInv) {
                opened = false; // closed: stop right here, never click with it closed
                stop(mc);
                return;
            }
            if (now - runStart > 3000) { // never hang with your inventory open
                stop(mc);
                return;
            }
        }
        switch (step) {
            case IDLE -> {
                if (!allowed || mc.currentScreen != null || p.isUsingItem() || anyBusy()) return;
                WraithClient w = WraithClient.get();
                if (w.modules().get(AutoTotem.class).isBusy() || AnchorController.isRunning() || InvUtil.handsBusy()) return;
                if (mc.world.getTime() % 5 != 0) return; // not the instant something runs out: a beat later
                Need n = missing(inv, needs);
                if (n == null) return;
                if (!Input.openInventory()) return; // your inventory key
                need = n;
                opened = true;
                running = this;
                runStart = now;
                next = now + 400;
                step = Step.OPENING;
            }
            case OPENING -> {
                if (inInv) {
                    pick(inv);
                } else if (now > next) {
                    stop(mc);
                }
            }
            case GLIDE -> {
                if (from < 0) {
                    step = Step.CLOSE;
                    next = gap();
                    return;
                }
                if (cursor.step()) {
                    step = Step.PRESS;
                    next = gap();
                }
            }
            case PRESS -> {
                if (now < next || !InventoryGate.safeToClick()) return;
                if (!p.playerScreenHandler.getCursorStack().isEmpty()) return;
                if (Cursor.hovered() != from) {
                    double[] c = Cursor.slotCentre(from);
                    if (c != null) Cursor.set(c[0], c[1]);
                    return;
                }
                // re-read right before the press: still that item there, still a slot for it
                if (need == null || !need.item().test(inv.getStack(from)) || to < 0) {
                    pick(inv);
                    return;
                }
                if (Input.inScreen(mc.options.hotbarKeys[to])) InventoryGate.clicked(); // the slot's number key, over the item
                step = Step.CLOSE;
                next = gap();
            }
            case CLOSE -> {
                if (now < next || !InventoryGate.safeToClose()) return;
                stop(mc);
            }
        }
    }

    private void pick(PlayerInventory inv) {
        from = need == null ? -1 : source(inv, need.item());
        to = need == null ? -1 : target(inv, need);
        if (from < 0 || to < 0) {
            from = -1;
            step = Step.GLIDE; // nothing to move: closes
            return;
        }
        cursor.glideTo(from, 35 + ThreadLocalRandom.current().nextInt(25));
        step = Step.GLIDE;
    }

    public void reset() {
        step = Step.IDLE;
        opened = false;
        need = null;
        if (running == this) running = null;
    }
}
