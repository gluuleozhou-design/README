package dev.wraith.gui.widget;

import dev.wraith.hud.HudElement;
import dev.wraith.keybind.Keybind;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.NumberSetting;
import dev.wraith.setting.Setting;

import java.util.List;

/** Anything shown as a row with a switch and expandable settings: a module or a HUD element. */
public interface Feature {
    String name();

    /** Wraith Nitro added or rebuilt part of it (a flame next to the name). */
    default boolean nitro() { return false; }

    String description();

    Icon icon();

    boolean toggleable();

    boolean enabled();

    void setEnabled(boolean on);

    List<Setting<?>> settings();

    default NumberSetting inline() { return null; }

    default Keybind keybind() { return Keybind.NONE; }

    default boolean favoritable() { return false; }

    /** A module (its switch plays the module sound itself); otherwise a HUD element. */
    default boolean isModule() { return false; }

    default boolean favorite() { return false; }

    default void toggleFavorite() {}

    /** True if any setting differs from its default. */
    default boolean changed() {
        for (Setting<?> s : settings()) if (!java.util.Objects.equals(s.get(), s.getDefault())) return true;
        return false;
    }

    default void resetSettings() { for (Setting<?> s : settings()) s.reset(); }

    static Feature of(Module m) {
        return new Feature() {
            public String name() { return m.getName(); }

            @Override
            public boolean nitro() { return m.isNitro(); }
            public String description() { return m.getDescription(); }
            public Icon icon() { return m.getIcon(); }
            public boolean toggleable() { return m.isToggleable(); }
            public boolean enabled() { return m.isEnabled(); }
            public void setEnabled(boolean on) { m.setEnabled(on, true); }
            public List<Setting<?>> settings() { return m.getSettings(); }
            public NumberSetting inline() { return m.getInlineSetting(); }
            public Keybind keybind() { return m.keybind.get(); }
            public boolean favoritable() { return m.isToggleable(); }
            public boolean isModule() { return true; }
            public boolean favorite() { return dev.wraith.WraithClient.get().config().isFavorite(m.getName()); }
            public void toggleFavorite() { dev.wraith.WraithClient.get().config().toggleFavorite(m.getName()); }
        };
    }

    static Feature of(HudElement e) {
        return new Feature() {
            public String name() { return e.getName(); }
            public String description() { return e.getDescription(); }
            public Icon icon() { return e.getIcon(); }
            public boolean toggleable() { return true; }
            public boolean enabled() { return e.isVisible(); }
            public void setEnabled(boolean on) { e.setVisible(on); }
            public List<Setting<?>> settings() { return e.getSettings(); }
        };
    }
}
