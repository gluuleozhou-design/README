package dev.wraith.gui;

import dev.wraith.gui.widget.Widget;
import dev.wraith.render.ParticleSystem;

/**
 * Per-screen interaction state shared by widgets: keyboard focus, the widget being dragged,
 * an open popup and the tooltip for this frame.
 */
public final class GuiState {
    /** Widget receiving key presses (text field, keybind listener). */
    public static Widget focused;
    /** Widget receiving drag and release events. */
    public static Widget dragging;
    /** Popup drawn above everything and receiving input first (dropdowns). */
    public static Widget overlay;
    /** Tooltip requested during this frame, drawn last. */
    public static String tooltip;
    /** Particle layer of the current screen, for sparks. */
    public static ParticleSystem particles;
    /** Size of the current screen in interface units (after the interface scale). */
    public static float screenW = 480f, screenH = 270f;
    /** Characters typed before this time are ignored (the key that was just captured as a keybind). */
    public static long swallowCharsUntil;

    /** Call after capturing a key press as a keybind so its character doesn't land in a text field. */
    public static void swallowNextChar() { swallowCharsUntil = System.currentTimeMillis() + 150; }

    private GuiState() {}

    public static void reset() {
        focused = null;
        dragging = null;
        overlay = null;
        tooltip = null;
    }

    public static void focus(Widget w) {
        if (focused != null && focused != w) focused.onFocusLost();
        focused = w;
    }

    public static void blur() { focus(null); }

    public static boolean isFocused(Widget w) { return focused == w; }
}
