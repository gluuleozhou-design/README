package dev.wraith.hud.elements;

import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.theme.Theme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.world.World;

public final class CoordinatesElement extends StatElement {
    public final BooleanSetting facing = add(new BooleanSetting("Direction", "Show the direction you face", true));
    public final BooleanSetting otherDimension = add(new BooleanSetting("Nether / Overworld", "Also show the matching position in the other dimension", false));

    private static final String[] DIRS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    public CoordinatesElement() {
        super("coordinates", "Coordinates", "Your position in the world", Icon.MOVE, true, AnchorX.LEFT, AnchorY.BOTTOM, 0f, 0f);
    }

    @Override
    protected String label() { return "XYZ"; }

    @Override
    protected String value() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return "0, 64, 0";
        String s = (int) Math.floor(mc.player.getX()) + ", " + (int) Math.floor(mc.player.getY()) + ", " + (int) Math.floor(mc.player.getZ());
        if (facing.get()) {
            float yaw = ((mc.player.getYaw() % 360f) + 360f) % 360f;
            s += "  " + DIRS[Math.round(yaw / 45f) % 8];
        }
        return s;
    }

    private String secondary() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return null;
        boolean nether = mc.world.getRegistryKey() == World.NETHER;
        double f = nether ? 8.0 : 0.125;
        return (nether ? "Overworld " : "Nether ") + (int) Math.floor(mc.player.getX() * f) + ", " + (int) Math.floor(mc.player.getZ() * f);
    }

    @Override
    public void measure(boolean editor) {
        super.measure(editor);
        if (otherDimension.get()) {
            String s = secondary();
            if (s != null) {
                width = Math.max(width, FontRenderer.width(s, FontStyle.SMALL) + PAD * 2f);
                height = H + 9f;
            }
        }
    }

    @Override
    public void render(DrawContext ctx, Theme t, float dt, boolean editor) {
        super.render(ctx, t, dt, editor);
        if (height > H) {
            String s = secondary();
            if (s != null) FontRenderer.drawV(ctx, s, PAD, H + 3f, t.textMuted, FontStyle.SMALL);
        }
    }
}
