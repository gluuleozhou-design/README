package dev.wraith.combat;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.mace.AttributeSwap;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/**
 * Your attack and use presses in game, routed to the combat features before vanilla sees them
 * (anchor macros, safe anchor chords, Attribute Swap, pearl tracking). They're recognised by your
 * attack and use keybinds, whatever those are set to: mouse buttons or keyboard keys, so a
 * rebound key works and a button that isn't your attack or use key is left alone.
 * Tracks which of the two is held so attack+use chords can be recognised.
 */
public final class ClickRouter {
    private static boolean attackDown, useDown;
    private static long attackAt, useAt;
    /** A key whose press a feature took over: its key repeats are taken over too. */
    private static InputUtil.Key swallowed;
    private static KeyBinding swallowedBinding;

    private ClickRouter() {}

    public static void reset() {
        attackDown = useDown = false;
        attackAt = useAt = 0;
        swallowed = null;
    }

    /** Your attack key is held. */
    public static boolean attackDown() { return attackDown; }

    /** Your use key is held. */
    public static boolean useDown() { return useDown; }

    public static long attackAt() { return attackAt; }

    public static long useAt() { return useAt; }

    /**
     * Mouse button event. @return the keybind (attack or use) whose press a feature took over, or
     * null. The press still goes through Minecraft's handler (so everything listening to input
     * sees your click); only vanilla's queued press of that keybind is taken back afterwards.
     */
    public static KeyBinding onMouse(int button, int action) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options == null) return null;
        return route(InputUtil.Type.MOUSE.createFromCode(button), mc.options.attackKey.matchesMouse(button),
                mc.options.useKey.matchesMouse(button), action);
    }

    /** Keyboard event. @return the keybind whose press a feature took over, or null (see {@link #onMouse}). */
    public static KeyBinding onKey(int key, int scancode, int action) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options == null) return null;
        KeyBinding atk = mc.options.attackKey, use = mc.options.useKey;
        return route(InputUtil.fromKeyCode(key, scancode), atk.matchesKey(key, scancode), use.matchesKey(key, scancode), action);
    }

    private static KeyBinding route(InputUtil.Key k, boolean isAttack, boolean isUse, int action) {
        if (!isAttack && !isUse) return null;
        MinecraftClient mc = MinecraftClient.getInstance();
        WraithClient w = WraithClient.get();
        if (action == GLFW.GLFW_RELEASE) {
            if (isAttack) attackDown = false;
            if (isUse) useDown = false;
            if (k.equals(swallowed)) swallowed = null;
            return null;
        }
        if (action != GLFW.GLFW_PRESS) return k.equals(swallowed) ? swallowedBinding : null; // key repeat of a taken-over press
        if (mc.currentScreen != null) {
            // releases that happen in menus never reach us; don't let a key look stuck
            attackDown = useDown = false;
            return null;
        }
        if (isAttack) attackDown = true;
        if (isUse) useDown = true;
        if (w == null || mc.player == null) return null;
        long now = System.currentTimeMillis();
        boolean taken = false;
        KeyBinding which = null;
        if (isUse) {
            useAt = now;
            boolean pearlMain = mc.player.getMainHandStack().isOf(net.minecraft.item.Items.ENDER_PEARL);
            boolean pearlOff = mc.player.getOffHandStack().isOf(net.minecraft.item.Items.ENDER_PEARL)
                    && !AnchorController.holdingTrigger() && mc.player.getMainHandStack().isEmpty();
            if (pearlOff) w.modules().get(dev.wraith.module.impl.combat.AutoPearlCrystal.class).onPearlThrown();
            if (pearlMain) {
                w.modules().get(dev.wraith.module.impl.mace.PearlCatch.class).onManualThrow();
                w.modules().get(dev.wraith.module.impl.combat.AutoPearlCrystal.class).onPearlThrown();
            } else {
                // a loaded crossbow on the ground: Auto Xbow takes the click (it shoots at the end itself)
                taken = w.modules().get(dev.wraith.module.impl.cart.AutoXbow.class).onRightPress() || AnchorController.onRightPress(now);
                if (taken) which = mc.options.useKey;
            }
        }
        if (isAttack && !taken) {
            attackAt = now;
            taken = AnchorController.onLeftPress(now) || w.modules().get(AttributeSwap.class).onAttackPress();
            if (taken) which = mc.options.attackKey;
        }
        if (taken) {
            swallowed = k;
            swallowedBinding = which;
        } else {
            // your own click goes through to vanilla: it counts towards the click pace
            if (isUse) Input.notePhysical(mc.options.useKey);
            if (isAttack) Input.notePhysical(mc.options.attackKey);
        }
        return which;
    }
}
