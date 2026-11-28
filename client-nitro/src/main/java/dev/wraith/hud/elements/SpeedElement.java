package dev.wraith.hud.elements;

import dev.wraith.render.Icon;
import dev.wraith.setting.ModeSetting;
import net.minecraft.client.MinecraftClient;

import java.util.Locale;

public final class SpeedElement extends StatElement {
    public final ModeSetting unit = add(new ModeSetting("Unit", "How speed is shown", "Blocks/s", "Blocks/s", "km/h"));

    private final double[] samples = new double[6];
    private int sample;
    private double lastX = Double.NaN, lastZ;
    private double speed;

    public SpeedElement() {
        super("speed", "Speed", "Horizontal movement speed", Icon.BOLT, true, AnchorX.LEFT, AnchorY.BOTTOM, 0f, -16f);
    }

    @Override
    public void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) {
            lastX = Double.NaN;
            speed = 0;
            return;
        }
        double x = mc.player.getX(), z = mc.player.getZ();
        if (!Double.isNaN(lastX)) {
            double dx = x - lastX, dz = z - lastZ;
            samples[sample++ % samples.length] = Math.sqrt(dx * dx + dz * dz) * 20.0;
            double sum = 0;
            for (double s : samples) sum += s;
            speed = sum / samples.length;
        }
        lastX = x;
        lastZ = z;
    }

    @Override
    protected String label() { return "Speed"; }

    @Override
    protected String value() {
        if (unit.is("km/h")) return String.format(Locale.ROOT, "%.1f km/h", speed * 3.6);
        return String.format(Locale.ROOT, "%.2f b/s", speed);
    }
}
