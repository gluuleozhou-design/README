package dev.wraith.module.impl.client;

import dev.wraith.render.Icon;
import dev.wraith.hud.HudElement;

public final class ArrayListModule extends HudLinkedModule {
    public ArrayListModule(HudElement element) {
        super("Module List", "Shows enabled modules on screen", element);
        icon(Icon.LIST);
    }
}
