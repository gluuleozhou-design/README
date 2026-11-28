package dev.wraith.keybind;

/** A keyboard key or mouse button, or nothing. Immutable. */
public record Keybind(Type type, int code) {
    public enum Type { NONE, KEY, MOUSE }

    public static final Keybind NONE = new Keybind(Type.NONE, -1);

    public static Keybind key(int glfwKey) { return new Keybind(Type.KEY, glfwKey); }

    public static Keybind mouse(int glfwButton) { return new Keybind(Type.MOUSE, glfwButton); }

    public boolean isNone() { return type == Type.NONE; }

    public boolean matchesKey(int key) { return type == Type.KEY && code == key; }

    public boolean matchesMouse(int button) { return type == Type.MOUSE && code == button; }

    public String displayName() { return KeyNames.name(this); }

    public String serialize() {
        return switch (type) {
            case NONE -> "none";
            case KEY -> "key:" + code;
            case MOUSE -> "mouse:" + code;
        };
    }

    public static Keybind parse(String s) {
        if (s == null) return NONE;
        try {
            if (s.startsWith("key:")) return key(Integer.parseInt(s.substring(4)));
            if (s.startsWith("mouse:")) return mouse(Integer.parseInt(s.substring(6)));
        } catch (NumberFormatException ignored) {
        }
        return NONE;
    }
}
