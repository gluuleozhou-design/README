package dev.wraith.module.impl.combat;

import dev.wraith.combat.AnchorController;
import dev.wraith.combat.Cursor;
import dev.wraith.combat.Input;
import dev.wraith.combat.InventoryGate;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pot PvP refill: when your hotbar runs low on healing potions it presses your inventory key,
 * glides the cursor onto a potion and presses the number key of an empty hotbar slot (exactly
 * how you'd move it yourself), one potion at a time, then closes the inventory with the
 * inventory key. Stops the moment the inventory closes or another screen opens.
 */
public final class PotRefill extends Module {
    public final NumberSetting keep = add(new NumberSetting("Keep in hotbar", "Refill when fewer healing potions than this are in your hotbar", 3, 1, 8, 1));
    public final NumberSetting delayMin = add(new NumberSetting("Delay min", "Shortest gap between two moves", 30, 30, 300, 5).suffix(" ms"));
    public final NumberSetting delayMax = add(new NumberSetting("Delay max", "Longest gap between two moves", 60, 30, 300, 5).suffix(" ms"));
    public final BooleanSetting onlyOutOfCombat = nitro(new BooleanSetting("Wait for a break", "Only refill when you haven't been hurt for 1.5 s and nobody is within 6 blocks", false));
    public final BooleanSetting smartOrder = nitro(new BooleanSetting("Smart order",
            "Strongest potions first (Healing II before I), and of those the one nearest the cursor, so each glide is short", true));

    private enum Step { IDLE, OPENING, GLIDE, PRESS, CLOSE }

    private Step step = Step.IDLE;
    private long next;
    private boolean opened;
    private int potSlot = -1, emptyHotbar = -1;
    private long runStart;
    private final Cursor cursor = new Cursor();

    public PotRefill() {
        super("Pot Refill", "Moves healing potions into your hotbar when it runs low", Category.COMBAT);
        icon(Icon.REFILL);
        sections(Section.POT, Section.NETH_POT);
    }

    public boolean isBusy() { return isEnabled() && step != Step.IDLE; }

    /** While refilling in an inventory it opened, the player's clicks and keys there are held back. */
    public boolean blocksInput() {
        return isBusy() && opened && MinecraftClient.getInstance().currentScreen instanceof InventoryScreen;
    }

    private static int hotbarPots(PlayerInventory inv) {
        int n = 0;
        for (int i = 0; i < 9; i++) if (AutoHealthPot.isHealing(inv.getStack(i))) n++;
        return n;
    }

    private static int emptyHotbar(PlayerInventory inv) {
        for (int i = 0; i < 9; i++) if (inv.getStack(i).isEmpty()) return i;
        return -1;
    }

    private static List<Integer> inventoryPots(PlayerInventory inv) {
        List<Integer> out = new ArrayList<>();
        for (int i = 9; i < 36; i++) if (AutoHealthPot.isHealing(inv.getStack(i))) out.add(i);
        Collections.shuffle(out);
        return out;
    }

    /** The next pot: the strongest, and of those the nearest the cursor (in the inventory screen). */
    private int smartNext(PlayerInventory inv, List<Integer> pots) {
        double[] at = Cursor.gui();
        int best = -1, bestAmp = -1;
        double bestD = Double.MAX_VALUE;
        for (int slot : pots) {
            int amp = strength(inv.getStack(slot));
            double[] c = Cursor.slotCentre(slot);
            double d = c == null || at == null ? 0 : Math.hypot(c[0] - at[0], c[1] - at[1]);
            if (amp > bestAmp || (amp == bestAmp && d < bestD)) {
                best = slot;
                bestAmp = amp;
                bestD = d;
            }
        }
        return best;
    }

    private static int strength(net.minecraft.item.ItemStack s) {
        var c = s.get(net.minecraft.component.DataComponentTypes.POTION_CONTENTS);
        if (c == null) return 0;
        for (var e : c.getEffects()) if (e.getEffectType().equals(net.minecraft.entity.effect.StatusEffects.INSTANT_HEALTH)) return e.getAmplifier();
        return 0;
    }

    private long lastHurtAt;

    private boolean onBreak(MinecraftClient mc, ClientPlayerEntity p) {
        if (System.currentTimeMillis() - lastHurtAt < 1500) return false;
        for (var o : mc.world.getPlayers()) if (o != p && o.isAlive() && o.squaredDistanceTo(p) < 36) return false;
        return true;
    }

    private long gap() {
        int lo = Math.min(delayMin.getInt(), delayMax.getInt()), hi = Math.max(delayMin.getInt(), delayMax.getInt());
        return System.currentTimeMillis() + lo + ThreadLocalRandom.current().nextInt(hi - lo + 1);
    }

    private void finish(MinecraftClient mc) {
        if (opened && mc.currentScreen instanceof InventoryScreen) AutoTotem.closeByKey(mc);
        opened = false;
        step = Step.IDLE;
    }

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || p.isCreative()) return;
        if (p.hurtTime > 0 && p.hurtTime >= p.maxHurtTime - 1) lastHurtAt = System.currentTimeMillis();
        PlayerInventory inv = p.getInventory();
        long now = System.currentTimeMillis();
        boolean inInv = mc.currentScreen instanceof InventoryScreen;
        if (mc.currentScreen != null && !inInv) {
            step = Step.IDLE;
            return;
        }
        if (step != Step.IDLE && step != Step.OPENING && !inInv) {
            step = Step.IDLE; // closed: stop, never click with it closed
            opened = false;
            return;
        }
        if (step != Step.IDLE && now - runStart > 4000) { // never hang with your inventory open
            finish(mc);
            return;
        }
        switch (step) {
            case IDLE -> {
                if (mc.currentScreen != null || AnchorController.isRunning() || p.isUsingItem()) return;
                if (dev.wraith.WraithClient.get().modules().get(AutoTotem.class).isBusy()) return;
                if (hotbarPots(inv) >= keep.getInt() || emptyHotbar(inv) < 0 || inventoryPots(inv).isEmpty()) return;
                if (onlyOutOfCombat.get() && !onBreak(mc, p)) return;
                if (mc.world.getTime() % 10 != 0) return;
                if (!Input.openInventory()) return; // your inventory key opens it
                opened = true;
                step = Step.OPENING;
                next = now + 400;
                runStart = now;
            }
            case OPENING -> {
                if (inInv) {
                    step = Step.GLIDE;
                    pickNext(inv);
                } else if (now > next) {
                    step = Step.IDLE;
                    opened = false;
                }
            }
            case GLIDE -> {
                if (potSlot < 0) {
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
                if (Cursor.hovered() != potSlot) {
                    double[] c = Cursor.slotCentre(potSlot);
                    if (c != null) Cursor.set(c[0], c[1]);
                    return;
                }
                // re-read the inventory right before the press: still a healing pot there, still an empty slot to put it in
                if (!AutoHealthPot.isHealing(inv.getStack(potSlot)) || emptyHotbar < 0 || !inv.getStack(emptyHotbar).isEmpty()) {
                    pickNext(inv);
                    step = Step.GLIDE;
                    return;
                }
                if (Input.inScreen(mc.options.hotbarKeys[emptyHotbar])) InventoryGate.clicked();
                step = Step.GLIDE;
                next = gap();
                pickNext(inv);
            }
            case CLOSE -> {
                if (now < next || !InventoryGate.safeToClose()) return;
                finish(mc);
            }
        }
    }

    private void pickNext(PlayerInventory inv) {
        emptyHotbar = emptyHotbar(inv);
        List<Integer> pots = inventoryPots(inv);
        if (emptyHotbar < 0 || pots.isEmpty() || hotbarPots(inv) >= keep.getInt() + 3) {
            potSlot = -1;
            return;
        }
        potSlot = smartOrder.get() ? smartNext(inv, pots) : pots.get(0); // main inventory index 9-35 is also its screen slot id
        cursor.glideTo(potSlot, 35 + ThreadLocalRandom.current().nextInt(25));
    }

    @Override
    public void onWorldChange() {
        step = Step.IDLE;
        opened = false;
    }
}
