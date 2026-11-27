package dev.wraith.module.impl.client;

import dev.wraith.module.Category;
import dev.wraith.render.Icon;
import dev.wraith.module.Module;

/** Master switch for every HUD element. */
public final class HudModule extends Module {
    public HudModule() {
        super("HUD", "Master switch for the heads-up display", Category.CLIENT);
        icon(Icon.MONITOR);
        storeEnabled(true);
    }

    @Override
    protected boolean showsInArrayListOption() { return false; }
}
