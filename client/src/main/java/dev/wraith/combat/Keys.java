package dev.wraith.combat;

import dev.wraith.WraithClient;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Your keybinds, as Wraith uses them. Every press Wraith makes goes to one of your own vanilla
 * bindings (attack, use, inventory, swap hands, number keys, movement, jump, sneak, sprint), and
 * every "is the player holding this?" check reads the key that binding is set to, whether it's a
 * keyboard key or a mouse button.
 * <p>
 * Wraith reads them when the game starts and again whenever you change one (vanilla tells it
 * when a binding changes or options are saved; it also re-checks once a second), and tells you
 * which new keys it picked up, or which ones aren't bound and so can't be pressed for you.
 */
public final class Keys {
    private Keys() {}

    private static volatile boolean changed = true;
    private static boolean first = true;
    private static int clock;
    private static final Map<KeyBinding, InputUtil.Key> saved = new LinkedHashMap<>();
    /** Keys without a key code (scancode-only keys) that are physically down, from raw input events. */
    private static final Set<InputUtil.Key> rawDown = new HashSet<>();

    /** A binding changed or options were saved: re-read them on the next tick. */
    public static void markChanged() { changed = true; }

    /** The bindings Wraith presses or reads. */
    public static KeyBinding[] used(GameOptions o) {
        List<KeyBinding> l = new ArrayList<>(List.of(o.attackKey, o.useKey, o.inventoryKey, o.swapHandsKey, o.sneakKey, o.sprintKey,
                o.jumpKey, o.forwardKey, o.backKey, o.leftKey, o.rightKey));
        l.addAll(List.of(o.hotbarKeys));
        return l.toArray(new KeyBinding[0]);
    }

    /** Start of every tick (menus included): re-read your keybinds if anything changed. */
    public static void tick() {
        clock++;
        if (!changed && clock % 20 != 0) return;
        changed = false;
        refresh();
    }

    private static void refresh() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options == null) return;
        List<String> changes = new ArrayList<>(), unbound = new ArrayList<>();
        for (KeyBinding k : used(mc.options)) {
            InputUtil.Key now = KeyBindingHelper.getBoundKeyOf(k);
            if (now == null) now = InputUtil.UNKNOWN_KEY;
            InputUtil.Key was = saved.put(k, now);
            if (!first && !now.equals(was)) changes.add(name(k) + " → " + keyName(now));
            if (now.equals(InputUtil.UNKNOWN_KEY)) unbound.add(name(k));
        }
        WraithClient w = WraithClient.get();
        if (w == null || w.notifications() == null) return; // too early: try again next time
        if (!changes.isEmpty()) w.notifications().info("Keybinds", "Wraith now presses your new keys: " + String.join(", ", changes));
        if (!unbound.isEmpty() && (first || !changes.isEmpty())) {
            w.notifications().warn("Keybinds", "Not bound, so Wraith can't press them for you: " + String.join(", ", unbound));
        }
        first = false;
    }

    /** "Attack: Left Button, Use: Right Button, ..." for Diagnostics. */
    public static String summary() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options == null) return "";
        StringBuilder sb = new StringBuilder();
        GameOptions o = mc.options;
        for (KeyBinding k : new KeyBinding[]{o.attackKey, o.useKey, o.inventoryKey, o.swapHandsKey, o.jumpKey, o.sneakKey, o.sprintKey}) {
            InputUtil.Key key = bound(k);
            if (sb.length() > 0) sb.append(", ");
            sb.append(name(k)).append(": ").append(key == null ? "not bound" : keyName(key));
        }
        sb.append(", Hotbar: ");
        for (int i = 0; i < 9; i++) {
            InputUtil.Key key = bound(o.hotbarKeys[i]);
            sb.append(i == 0 ? "" : " ").append(key == null ? "-" : keyName(key));
        }
        return sb.toString();
    }

    public static String name(KeyBinding k) { return Text.translatable(k.getTranslationKey()).getString(); }

    public static String keyName(InputUtil.Key k) { return k.getLocalizedText().getString(); }

    /** What {@code k} is bound to right now, or null if it isn't bound. */
    public static InputUtil.Key bound(KeyBinding k) {
        InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(k);
        return key == null || key.equals(InputUtil.UNKNOWN_KEY) ? null : key;
    }

    /**
     * Is the key {@code k} is set to physically held down right now? Keyboard keys, mouse buttons
     * and scancode-only keys all count. With a screen open nothing counts as held (vanilla lets go
     * of every key there and re-reads them itself when it closes).
     */
    public static boolean held(KeyBinding k) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.currentScreen != null) return false;
        InputUtil.Key key = bound(k);
        if (key == null) return false;
        long window = mc.getWindow().getHandle();
        return switch (key.getCategory()) {
            case KEYSYM -> InputUtil.isKeyPressed(window, key.getCode());
            case MOUSE -> GLFW.glfwGetMouseButton(window, key.getCode()) == GLFW.GLFW_PRESS;
            case SCANCODE -> rawDown.contains(key);
        };
    }

    /** Raw keyboard event (before anything can cancel it): tracks scancode-only keys. */
    public static void onRawKey(int key, int scancode, int action) {
        if (key != GLFW.GLFW_KEY_UNKNOWN) return; // keys with a key code are asked of GLFW directly
        InputUtil.Key k = InputUtil.fromKeyCode(key, scancode);
        if (action == GLFW.GLFW_RELEASE) rawDown.remove(k);
        else rawDown.add(k);
    }

    /** Lost focus or changed world: nothing is held any more. */
    public static void releaseAll() { rawDown.clear(); }
}
