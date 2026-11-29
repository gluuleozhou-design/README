package dev.wraith.keybind;

import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Human-friendly names for keys and mouse buttons. */
public final class KeyNames {
    private KeyNames() {}

    public static String name(Keybind bind) {
        return switch (bind.type()) {
            case NONE -> "None";
            case MOUSE -> mouse(bind.code());
            case KEY -> key(bind.code());
        };
    }

    private static String mouse(int button) {
        return switch (button) {
            case GLFW.GLFW_MOUSE_BUTTON_LEFT -> "Left click";
            case GLFW.GLFW_MOUSE_BUTTON_RIGHT -> "Right click";
            case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> "Middle click";
            default -> "Mouse " + (button + 1);
        };
    }

    private static String key(int code) {
        switch (code) {
            case GLFW.GLFW_KEY_RIGHT_SHIFT: return "Right Shift";
            case GLFW.GLFW_KEY_LEFT_SHIFT: return "Left Shift";
            case GLFW.GLFW_KEY_RIGHT_CONTROL: return "Right Ctrl";
            case GLFW.GLFW_KEY_LEFT_CONTROL: return "Left Ctrl";
            case GLFW.GLFW_KEY_RIGHT_ALT: return "Right Alt";
            case GLFW.GLFW_KEY_LEFT_ALT: return "Left Alt";
            case GLFW.GLFW_KEY_SPACE: return "Space";
            case GLFW.GLFW_KEY_TAB: return "Tab";
            case GLFW.GLFW_KEY_CAPS_LOCK: return "Caps Lock";
            case GLFW.GLFW_KEY_ENTER: return "Enter";
            case GLFW.GLFW_KEY_BACKSPACE: return "Backspace";
            case GLFW.GLFW_KEY_INSERT: return "Insert";
            case GLFW.GLFW_KEY_DELETE: return "Delete";
            case GLFW.GLFW_KEY_HOME: return "Home";
            case GLFW.GLFW_KEY_END: return "End";
            case GLFW.GLFW_KEY_PAGE_UP: return "Page Up";
            case GLFW.GLFW_KEY_PAGE_DOWN: return "Page Down";
            case GLFW.GLFW_KEY_UP: return "Up";
            case GLFW.GLFW_KEY_DOWN: return "Down";
            case GLFW.GLFW_KEY_LEFT: return "Left";
            case GLFW.GLFW_KEY_RIGHT: return "Right";
            case GLFW.GLFW_KEY_GRAVE_ACCENT: return "`";
            default: break;
        }
        if (code >= GLFW.GLFW_KEY_F1 && code <= GLFW.GLFW_KEY_F25) return "F" + (code - GLFW.GLFW_KEY_F1 + 1);
        if (code >= GLFW.GLFW_KEY_KP_0 && code <= GLFW.GLFW_KEY_KP_9) return "Num " + (code - GLFW.GLFW_KEY_KP_0);
        try {
            String s = InputUtil.fromKeyCode(code, 0).getLocalizedText().getString();
            if (s.length() == 1) return s.toUpperCase();
            return s;
        } catch (RuntimeException e) {
            return "Key " + code;
        }
    }
}
