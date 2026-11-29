package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;

/**
 * Decides when an automated inventory click is one a real player could have made, so
 * inventory checks (Grim's Inventory checks and similar) have nothing to see:
 * <ul>
 *   <li>the inventory screen is actually open on your side,</li>
 *   <li>it has been open for at least one tick (the server has seen you settle into it),</li>
 *   <li>no movement key is held (no walking, strafing or jumping with it open), you've stopped
 *   sprinting and aren't using an item, and the server has seen that for a tick,</li>
 *   <li>at most one click per tick, and closing only a tick after the last click.</li>
 * </ul>
 */
public final class InventoryGate {
    private static Screen screen;
    private static int openTicks, calmTicks, sinceClick = 100;

    private InventoryGate() {}

    /** Called at the start of every tick. */
    public static void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Screen s = mc.currentScreen;
        if (s != screen) {
            screen = s;
            openTicks = 0;
        } else {
            openTicks++;
        }
        ClientPlayerEntity p = mc.player;
        var o = mc.options;
        // still: no movement key, jump or sneak held (vanilla lets go of them when a screen opens),
        // not sprinting, not using an item
        boolean keysStill = !o.forwardKey.isPressed() && !o.backKey.isPressed() && !o.leftKey.isPressed() && !o.rightKey.isPressed()
                && !o.jumpKey.isPressed();
        boolean calm = p != null && keysStill && !p.isSprinting() && !p.isUsingItem();
        calmTicks = calm ? calmTicks + 1 : 0;
        sinceClick++;
    }

    public static boolean safeToClick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.currentScreen instanceof HandledScreen<?> && mc.currentScreen == screen
                && openTicks >= 1 && calmTicks >= 1 && sinceClick >= 1;
    }

    public static void clicked() { sinceClick = 0; }

    public static boolean safeToClose() { return sinceClick >= 1; }

    /** True while an automated inventory run must not be disturbed by the player's input. */
    public static boolean inputBlocked() {
        dev.wraith.WraithClient w = dev.wraith.WraithClient.get();
        if (w == null || w.modules() == null) return false;
        return w.modules().get(dev.wraith.module.impl.combat.AutoTotem.class).blocksInput()
                || w.modules().get(dev.wraith.module.impl.combat.PotRefill.class).blocksInput()
                || w.modules().get(dev.wraith.module.impl.cart.AutoInstaCart.class).blocksInput()
                || w.modules().get(dev.wraith.module.impl.cart.AutoXbow.class).blocksInput();
    }
}
