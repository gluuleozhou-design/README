package dev.wraith.combat;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.combat.AnchorMacro;
import dev.wraith.module.impl.combat.AutoTotem;
import dev.wraith.module.impl.combat.SafeAnchor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/**
 * The key sequences the anchor macros and Auto Totem run, worked out from your hotbar and your
 * keybinds: which number key reaches your anchors, your glowstone and your totem, and which
 * keys are your use, attack, offhand and inventory keys. Anchor Controller takes its slots from
 * here, so the sequence you're shown is the one that runs. It's worked out again whenever your
 * hotbar or keybinds change, and you're told the new sequence.
 */
public final class KeyPlans {
    private KeyPlans() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    // ------------------------------------------------------------------ slots

    /** Hotbar slot of your anchors (the one used last time if it still has them), or -1. */
    public static int anchorSlot(int prefer) { return InvUtil.findHotbar(Items.RESPAWN_ANCHOR, prefer); }

    /** Hotbar slot of your glowstone, or -1. */
    public static int glowSlot(int prefer) { return InvUtil.findHotbar(Items.GLOWSTONE, prefer); }

    private static boolean runItem(ItemStack s) { return s.isOf(Items.GLOWSTONE) || s.isOf(Items.RESPAWN_ANCHOR); }

    /** The slot that blows the anchor up: your totem slot (anything but glowstone or an anchor works), or -1. */
    public static int triggerSlot() {
        ClientPlayerEntity p = mc().player;
        if (p == null) return -1;
        int t = Totems.hotbarSlot();
        if (t >= 0 && t < 9 && !runItem(p.getInventory().getStack(t))) return t;
        return InvUtil.findHotbar(Items.TOTEM_OF_UNDYING, -1);
    }

    // ------------------------------------------------------------------ names

    /** Your key for {@code kb}, as the game names it ("1", "F", "Right Button"), or "unbound". */
    public static String key(KeyBinding kb) {
        InputUtil.Key k = Keys.bound(kb);
        return k == null ? "unbound" : Keys.keyName(k);
    }

    private static String slotKey(int slot) { return slot < 0 || slot > 8 ? "?" : key(mc().options.hotbarKeys[slot]); }

    // ------------------------------------------------------------------ sequences

    /** "Hold 4 + Right Button: 1 Right Button (anchor) → 2 Right Button (charge) → 4 Right Button (blow up)". */
    public static String anchor(boolean safe) {
        if (mc().player == null || mc().options == null) return "";
        int a = anchorSlot(-1), g = glowSlot(-1), t = triggerSlot();
        if (a < 0) return "no anchors in your hotbar";
        if (g < 0) return "no glowstone in your hotbar";
        String use = key(mc().options.useKey), atk = key(mc().options.attackKey);
        WraithClient w = WraithClient.get();
        int charges = w == null ? 1 : w.modules().get(AnchorMacro.class).charges.getInt();
        String trig = t < 0 ? "your totem slot" : slotKey(t);
        StringBuilder sb = new StringBuilder();
        sb.append(safe ? "On " + trig + ", " + use + " + " + atk + ": " : "On " + trig + ", " + use + ": ");
        sb.append(slotKey(a)).append(' ').append(use).append(" (anchor) → ");
        sb.append(slotKey(g)).append(' ').append(use).append(safe || charges <= 1 ? " (charge)" : " ×" + charges + " (charge)").append(" → ");
        if (safe) sb.append(use).append(" (glowstone shield) → ");
        sb.append(trig).append(' ').append(use).append(" (blow up)");
        return sb.toString();
    }

    /** Compact for the module list: "1 › 2 › 4". */
    public static String anchorCompact(boolean safe) {
        if (mc().player == null || mc().options == null) return null;
        int a = anchorSlot(-1), g = glowSlot(-1), t = triggerSlot();
        if (a < 0 || g < 0) return "missing items";
        return slotKey(a) + " › " + slotKey(g) + (safe ? " › " + slotKey(g) : "") + " › " + (t < 0 ? "?" : slotKey(t));
    }

    /** Auto Totem: how each hand gets its totem back, in your keys. */
    public static String totem() {
        if (mc().player == null || mc().options == null) return "";
        WraithClient w = WraithClient.get();
        AutoTotem at = w == null ? null : w.modules().get(AutoTotem.class);
        String inv = key(mc().options.inventoryKey), off = key(mc().options.swapHandsKey);
        int hot = Totems.hotbarSlot();
        String hotKey = hot < 0 ? "your totem slot's key" : slotKey(hot);
        StringBuilder sb = new StringBuilder();
        if (at != null && at.fromHotbarSwap.get() && hot >= 0) {
            sb.append("Offhand: ").append(hotKey).append(" → ").append(off).append(" (offhand) → back to your slot");
            sb.append("; totem slot: ").append(inv).append(" → hover a totem → ").append(hotKey).append(" → ").append(inv);
        } else {
            sb.append("Offhand: ").append(inv).append(" → hover a totem → ").append(off).append(" → ").append(inv);
            if (hot >= 0) sb.append("; totem slot: ").append(inv).append(" → hover a totem → ").append(hotKey).append(" → ").append(inv);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ telling you when they change

    private static String lastAnchor = "", lastSafe = "", lastTotem = "";
    private static int clock;

    /** Every tick: when your hotbar or keybinds change a sequence, say what the new one is. */
    public static void tick() {
        if (++clock % 20 != 0) return;
        WraithClient w = WraithClient.get();
        if (w == null || w.modules() == null || w.notifications() == null || mc().player == null || mc().currentScreen != null) return;
        lastAnchor = announce(w, w.modules().get(AnchorMacro.class).isEnabled(), "Anchor Macro", anchor(false), lastAnchor);
        lastSafe = announce(w, w.modules().get(SafeAnchor.class).isEnabled(), "Safe Anchor", anchor(true), lastSafe);
        lastTotem = announce(w, w.modules().get(AutoTotem.class).isEnabled(), "Auto Totem", totem(), lastTotem);
    }

    private static String announce(WraithClient w, boolean on, String who, String now, String last) {
        if (!on) return "";
        if (!now.isEmpty() && !now.equals(last)) w.notifications().info(who, now);
        return now;
    }
}
