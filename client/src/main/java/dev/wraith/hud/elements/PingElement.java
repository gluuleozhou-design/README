package dev.wraith.hud.elements;

import dev.wraith.render.Icon;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.PlayerListEntry;

public final class PingElement extends StatElement {
    private int ping = -1;

    public PingElement() {
        super("ping", "Ping", "Latency to the server", Icon.MONITOR, true, AnchorX.LEFT, AnchorY.TOP, 0f, 36f);
    }

    @Override
    public void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayNetworkHandler nh = mc.getNetworkHandler();
        if (mc.player == null || nh == null) {
            ping = -1;
            return;
        }
        PlayerListEntry e = nh.getPlayerListEntry(mc.player.getUuid());
        ping = e == null ? -1 : e.getLatency();
    }

    @Override
    protected String label() { return "Ping"; }

    @Override
    protected String value() { return ping < 0 ? "-- ms" : ping + " ms"; }

    @Override
    protected int valueColor(Theme t) {
        if (ping < 0 || ping < 80) return t.text;
        if (ping < 180) return ColorUtil.lerp(t.text, 0xFFFFC46B, 0.7f);
        return ColorUtil.lerp(t.text, t.danger, 0.8f);
    }
}
