package dev.wraith.hook;

import dev.wraith.WraithClient;
import dev.wraith.combat.ClickRouter;
import dev.wraith.combat.Input;
import dev.wraith.combat.InventoryGate;
import dev.wraith.combat.Keys;
import dev.wraith.util.Compat;
import dev.wraith.util.Log;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWKeyCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;

/**
 * The reflect edition's input hook, in place of {@code KeyboardMixin} and {@code MouseMixin}.
 * <p>
 * Minecraft registers GLFW callbacks for the key and mouse-button events on its window. This
 * installs its own callbacks in front of them: ours runs first (the old mixin {@code HEAD}), and
 * unless it decides to swallow the event it calls Minecraft's callback (what a real press would
 * reach), then finishes (the old {@code TAIL}). "Cancel" is simply not forwarding. Wraith's own
 * presses ({@link #sendKey}/{@link #sendMouseButton}) call Minecraft's stored callback directly, so
 * they bypass this wrapper and are handled exactly as a real press — no interception of our own
 * input, and no synthetic-guard race.
 * <p>
 * Nothing here needs the window to exist at mod-init time: {@link #install()} is called on the
 * first tick (and retried), by when Minecraft has set its own callbacks.
 */
public final class InputHook {
    private InputHook() {}

    private static GLFWKeyCallback mcKey;              // Minecraft's own callbacks, kept so we can forward to them
    private static GLFWMouseButtonCallback mcMouse;
    private static GLFWKeyCallback ourKey;             // our wrappers, kept referenced so GLFW doesn't free them
    private static GLFWMouseButtonCallback ourMouse;
    private static boolean installed;

    /** Installs the wrappers if the window is up and it hasn't happened yet. Safe to call repeatedly. */
    public static synchronized void install() {
        if (installed) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.getWindow() == null) return;
        long window = mc.getWindow().getHandle();
        if (window == 0L) return;
        try {
            ourKey = GLFWKeyCallback.create(InputHook::onKey);
            ourMouse = GLFWMouseButtonCallback.create(InputHook::onMouseButton);
            mcKey = GLFW.glfwSetKeyCallback(window, ourKey);            // returns Minecraft's previous callback
            mcMouse = GLFW.glfwSetMouseButtonCallback(window, ourMouse);
            installed = true;
            Log.info("Wraith input hook installed (GLFW callbacks wrapped)");
        } catch (Throwable t) {
            Log.error("Couldn't install the input hook; keybinds fall back to polling", t);
        }
    }

    /** Minecraft's key handler, for one of Wraith's own presses. */
    public static void sendKey(long window, int key, int scancode, int action, int mods) {
        if (!installed) install();
        if (mcKey != null) mcKey.invoke(window, key, scancode, action, mods);
    }

    /** Minecraft's mouse-button handler, for one of Wraith's own clicks. */
    public static void sendMouseButton(long window, int button, int action, int mods) {
        if (!installed) install();
        if (mcMouse != null) mcMouse.invoke(window, button, action, mods);
    }

    // ------------------------------------------------------------------ the wrappers

    private static void onKey(long window, int key, int scancode, int action, int mods) {
        if (!handleKey(window, key, scancode, action)) {
            if (mcKey != null) mcKey.invoke(window, key, scancode, action, mods); // forward (not swallowed)
            Input.applySwallow();                                                  // old TAIL
        }
    }

    /** @return true to swallow the event (don't let Minecraft see it). Mirrors KeyboardMixin's HEAD. */
    private static boolean handleKey(long window, int key, int scancode, int action) {
        Input.clearSwallow();
        if (Input.synthetic()) return false;                   // one of our own presses leaked in: let it pass
        WraithClient wraith = WraithClient.get();
        if (wraith == null) return false;
        Compat.keyHook++;
        Keys.onRawKey(key, scancode, action);
        if (action != GLFW.GLFW_RELEASE && InventoryGate.inputBlocked()) return true;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (action == GLFW.GLFW_PRESS && mc.currentScreen == null) {
            boolean attack = mc.options.attackKey.matchesKey(key, scancode);
            if ((attack || mc.options.useKey.matchesKey(key, scancode))
                    && dev.wraith.module.impl.render.Freelook.handleClick(attack)) return true;
            dev.wraith.module.impl.render.Freelook.inputDuringCapture();
        }
        if (wraith.keybinds().onKey(window, key, action)) return true;
        if (action == GLFW.GLFW_REPEAT && mc.currentScreen == null && dev.wraith.module.impl.render.Freelook.active()
                && (mc.options.attackKey.matchesKey(key, scancode) || mc.options.useKey.matchesKey(key, scancode))) return true;
        KeyBinding taken = ClickRouter.onKey(key, scancode, action);
        if (taken != null) Input.swallowNext(taken);
        return false;
    }

    private static void onMouseButton(long window, int button, int action, int mods) {
        if (!handleMouse(window, button, action)) {
            if (mcMouse != null) mcMouse.invoke(window, button, action, mods);
            Input.applySwallow();
        }
    }

    /** @return true to swallow. Mirrors MouseMixin's onMouseButton HEAD. */
    private static boolean handleMouse(long window, int button, int action) {
        Input.clearSwallow();
        if (Input.synthetic()) return false;
        WraithClient wraith = WraithClient.get();
        if (wraith == null) return false;
        Compat.mouseHook++;
        if (action != GLFW.GLFW_RELEASE && InventoryGate.inputBlocked()) return true;
        wraith.keybinds().onMouse(window, button, action);
        MinecraftClient mc = MinecraftClient.getInstance();
        if (action == GLFW.GLFW_PRESS && mc.currentScreen == null) {
            boolean attack = mc.options.attackKey.matchesMouse(button);
            if ((attack || mc.options.useKey.matchesMouse(button))
                    && dev.wraith.module.impl.render.Freelook.handleClick(attack)) return true;
            dev.wraith.module.impl.render.Freelook.inputDuringCapture();
        }
        KeyBinding taken = ClickRouter.onMouse(button, action);
        if (taken != null) Input.swallowNext(taken);
        return false;
    }
}
