package dev.wraith.keybind;

import dev.wraith.WraithClient;
import dev.wraith.gui.ClickGui;
import dev.wraith.module.Module;
import dev.wraith.module.impl.client.ClickGuiModule;
import dev.wraith.util.Log;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.glfw.GLFW;

/**
 * Routes raw key and mouse presses to module keybinds. Binds only fire in game (no screen
 * open), so typing in chat or a menu never toggles anything.
 */
public final class KeybindManager {
    private final WraithClient wraith;

    public KeybindManager(WraithClient wraith) {
        this.wraith = wraith;
        Log.info("KeybindManager initialized");
    }

    private boolean inGame(long window) {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.getWindow() != null && window == mc.getWindow().getHandle()
                && mc.currentScreen == null && mc.getOverlay() == null && mc.player != null;
    }

    /** When each bound key or button (key code, or -100 - button) last came through the key/mouse hook. */
    private final java.util.Map<Integer, Long> hooked = new java.util.HashMap<>();
    /** Whether each bound key or button was down at the last poll. */
    private final java.util.Map<Integer, Boolean> wasDown = new java.util.HashMap<>();

    /**
     * Every frame: binds read straight from the keyboard and mouse. Normally the key and mouse
     * hooks see a press first and this does nothing; on a launcher that takes keys before Wraith's
     * hook gets them (or where that hook can't run), a press the hooks didn't see in the last
     * quarter second fires the bind from here.
     */
    public void poll() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.getWindow() == null) return;
        long handle = mc.getWindow().getHandle();
        boolean inGame = inGame(handle);
        long now = System.currentTimeMillis();
        java.util.Set<Integer> codes = new java.util.HashSet<>();
        for (Module m : wraith.modules().getModules()) {
            add(codes, m.keybind.get());
            if (m instanceof dev.wraith.module.Triggerable t) add(codes, t.triggerKey().get());
        }
        for (int code : codes) {
            boolean down;
            try {
                down = code >= 0 ? GLFW.glfwGetKey(handle, code) == GLFW.GLFW_PRESS : GLFW.glfwGetMouseButton(handle, -100 - code) == GLFW.GLFW_PRESS;
            } catch (RuntimeException e) {
                continue;
            }
            boolean was = wasDown.getOrDefault(code, false);
            wasDown.put(code, down);
            if (!down || was || !inGame) continue;
            Long seen = hooked.get(code);
            if (seen != null && now - seen < 250) continue; // the hook had it
            dev.wraith.util.Compat.keysFromPolling++;
            if (code >= 0) press(code);
            else mouse(-100 - code);
        }
    }

    private static void add(java.util.Set<Integer> codes, dev.wraith.keybind.Keybind k) {
        if (k.type() == dev.wraith.keybind.Keybind.Type.KEY && k.code() >= 0) codes.add(k.code());
        else if (k.type() == dev.wraith.keybind.Keybind.Type.MOUSE) codes.add(-100 - k.code());
    }

    /** @return true if the key was consumed and vanilla should not see it. */
    public boolean onKey(long window, int key, int action) {
        if (action != GLFW.GLFW_PRESS || key == GLFW.GLFW_KEY_UNKNOWN) return false;
        hooked.put(key, System.currentTimeMillis());
        if (!inGame(window)) return false;
        return press(key);
    }

    private boolean press(int key) {
        boolean consumed = wraith.config().onKey(key);
        for (Module m : wraith.modules().getModules()) {
            if (m instanceof dev.wraith.module.Triggerable t && m.isEnabled() && t.triggerKey().get().matchesKey(key)) {
                runTrigger(m, t);
                consumed = true;
            }
            if (!m.keybind.get().matchesKey(key)) continue;
            consumed |= trigger(m);
        }
        return consumed;
    }

    public void onMouse(long window, int button, int action) {
        if (action != GLFW.GLFW_PRESS) return;
        hooked.put(-100 - button, System.currentTimeMillis());
        if (!inGame(window)) return;
        mouse(button);
    }

    private void mouse(int button) {
        wraith.config().onMouse(button);
        for (Module m : wraith.modules().getModules()) {
            if (m instanceof dev.wraith.module.Triggerable t && m.isEnabled() && t.triggerKey().get().matchesMouse(button)) runTrigger(m, t);
            if (m.keybind.get().matchesMouse(button)) trigger(m);
        }
    }

    private void runTrigger(Module m, dev.wraith.module.Triggerable t) {
        try {
            t.trigger();
        } catch (RuntimeException e) {
            Log.error(m.getName() + " trigger failed", e);
        }
    }

    private boolean trigger(Module m) {
        try {
            if (m instanceof ClickGuiModule) {
                MinecraftClient.getInstance().setScreen(new ClickGui());
                return true;
            }
            m.toggle();
        } catch (RuntimeException e) {
            Log.error("Keybind for " + m.getName() + " failed", e);
        }
        return false;
    }
}
