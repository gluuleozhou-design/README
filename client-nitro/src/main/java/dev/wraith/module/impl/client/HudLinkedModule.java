package dev.wraith.module.impl.client;

import dev.wraith.hud.HudElement;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.setting.Setting;

/**
 * A module whose on/off state is a HUD element's visibility, so toggling it in the module
 * list and in the HUD editor always agree. Its settings are the element's settings.
 */
public abstract class HudLinkedModule extends Module {
    protected final HudElement element;

    protected HudLinkedModule(String name, String description, HudElement element) {
        super(name, description, Category.CLIENT);
        this.element = element;
        for (Setting<?> s : element.getSettings()) {
            add(s);
            if (s.isNitro()) markNitro(); // a Nitro setting on the element: the module gets the flame too
        }
    }

    public HudElement getElement() { return element; }

    @Override
    public boolean isEnabled() { return element.isVisible(); }

    @Override
    protected void storeEnabled(boolean value) { element.setVisible(value); }

    @Override
    protected boolean showsInArrayListOption() { return false; }
}
