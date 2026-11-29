package dev.wraith.module.impl.client;

import dev.wraith.render.Icon;
import dev.wraith.hud.HudElement;

public final class WatermarkModule extends HudLinkedModule {
    public WatermarkModule(HudElement element) {
        super("Watermark", "The WRAITH wordmark in the corner", element);
        icon(Icon.LOGO);
    }
}
