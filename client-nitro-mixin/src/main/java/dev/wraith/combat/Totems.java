package dev.wraith.combat;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.combat.AutoTotem;
import dev.wraith.module.impl.combat.HoverTotem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared totem bookkeeping: which hotbar slot is "the totem slot", what needs refilling, and
 * where spare totems are. Used by Auto Totem, Hover Totem and the anchor macros.
 */
public final class Totems {
    private static int remembered = -1;

    private Totems() {}

    /** Learns the totem slot from where the player keeps a totem. Called every tick. */
    public static void tick() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        PlayerInventory inv = p.getInventory();
        if (remembered >= 0 && InvUtil.isTotem(inv.getStack(remembered))) return;
        if (InvUtil.isTotem(inv.getStack(inv.selectedSlot))) {
            remembered = inv.selectedSlot;
            return;
        }
        if (remembered < 0) {
            for (int i = 0; i < 9; i++) {
                if (InvUtil.isTotem(inv.getStack(i))) {
                    remembered = i;
                    return;
                }
            }
        }
    }

    /** The hotbar totem slot (0-8): a module's fixed choice, else the learned one, else -1. */
    public static int hotbarSlot() {
        WraithClient w = WraithClient.get();
        if (w != null) {
            AutoTotem at = w.modules().get(AutoTotem.class);
            if (at.isEnabled() && at.slot.getInt() > 0) return at.slot.getInt() - 1;
            HoverTotem ht = w.modules().get(HoverTotem.class);
            if (ht.isEnabled() && ht.slot.getInt() > 0) return ht.slot.getInt() - 1;
        }
        return remembered;
    }

    private static boolean needs(ItemStack s, boolean replace) {
        return !InvUtil.isTotem(s) && (s.isEmpty() || replace);
    }

    public static boolean offhandNeeds(boolean replace) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p != null && needs(p.getOffHandStack(), replace);
    }

    public static boolean hotbarNeeds(boolean replace) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        int slot = hotbarSlot();
        return p != null && slot >= 0 && needs(p.getInventory().getStack(slot), replace);
    }

    /** Inventory indices (PlayerInventory numbering) holding spare totems. */
    public static List<Integer> spares(boolean includeHotbar) {
        List<Integer> out = new ArrayList<>();
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return out;
        PlayerInventory inv = p.getInventory();
        int hot = hotbarSlot();
        for (int i = 9; i < 36; i++) if (InvUtil.isTotem(inv.getStack(i))) out.add(i);
        if (includeHotbar) for (int i = 0; i < 9; i++) if (i != hot && InvUtil.isTotem(inv.getStack(i))) out.add(i);
        return out;
    }

    /** Player-inventory screen slot id for a PlayerInventory index (hotbar 36-44, main 9-35, offhand 45). */
    public static int screenSlot(int invIndex) {
        if (invIndex < 9) return 36 + invIndex;
        if (invIndex == 40) return 45;
        return invIndex;
    }

    /** Selects the hotbar totem right after an offhand pop (vanilla uses a main-hand totem first). */
    public static boolean offhandJustPopped() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p != null && InvUtil.isTotem(p.getOffHandStack()) && !InvUtil.isTotem(p.getMainHandStack());
    }
}
