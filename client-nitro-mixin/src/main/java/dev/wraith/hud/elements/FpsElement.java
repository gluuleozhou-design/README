package dev.wraith.hud.elements;

import dev.wraith.render.Icon;
import net.minecraft.client.MinecraftClient;

public final class FpsElement extends StatElement {
    public FpsElement() {
        super("fps", "FPS", "Frames per second", Icon.GAUGE, true, AnchorX.LEFT, AnchorY.TOP, 0f, 20f);
    }

    @Override
    protected String label() { return "FPS"; }

    @Override
    protected String value() { return Integer.toString(MinecraftClient.getInstance().getCurrentFps()); }
}
