package dev.wraith.module.impl.client;

import dev.wraith.keybind.Keybind;
import dev.wraith.module.Category;
import dev.wraith.render.Icon;
import dev.wraith.module.Module;
import org.lwjgl.glfw.GLFW;

/** The menu itself. Not toggleable: its keybind opens the ClickGUI. */
public final class ClickGuiModule extends Module {
    public ClickGuiModule() {
        super("ClickGUI", "Opens this menu", Category.CLIENT, Keybind.key(GLFW.GLFW_KEY_RIGHT_SHIFT));
        icon(Icon.SLIDERS);
    }

    @Override
    public boolean isToggleable() { return false; }
}
