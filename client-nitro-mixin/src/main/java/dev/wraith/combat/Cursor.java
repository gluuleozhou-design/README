package dev.wraith.combat;

import dev.wraith.mixin.HandledScreenAccessor;
import dev.wraith.mixin.MouseAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.util.Window;
import net.minecraft.screen.slot.Slot;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.ThreadLocalRandom;

/** The real mouse cursor in inventory screens: gliding it to a slot and checking what's hovered. */
public final class Cursor {
    private double fromX, fromY, toX, toY, bulge;
    private long start;
    private int dur;
    private boolean active;

    public static double[] gui() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Window w = mc.getWindow();
        return new double[]{mc.mouse.getX() * w.getScaledWidth() / w.getWidth(), mc.mouse.getY() * w.getScaledHeight() / w.getHeight()};
    }

    public static void set(double gx, double gy) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Window w = mc.getWindow();
        double px = gx * w.getWidth() / w.getScaledWidth(), py = gy * w.getHeight() / w.getScaledHeight();
        GLFW.glfwSetCursorPos(w.getHandle(), px, py);
        ((MouseAccessor) mc.mouse).wraith$setX(px);
        ((MouseAccessor) mc.mouse).wraith$setY(py);
    }

    /** Centre of screen slot {@code slotId} in GUI coordinates, or null. */
    public static double[] slotCentre(int slotId) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!(mc.currentScreen instanceof HandledScreen<?> screen) || mc.player == null) return null;
        Slot s = screen.getScreenHandler().getSlot(slotId);
        HandledScreenAccessor a = (HandledScreenAccessor) screen;
        return new double[]{a.wraith$getX() + s.x + 8, a.wraith$getY() + s.y + 8};
    }

    /** Screen slot id currently under the cursor, or -1. */
    public static int hovered() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!(mc.currentScreen instanceof HandledScreen<?> screen)) return -1;
        Slot s = ((HandledScreenAccessor) screen).wraith$getFocusedSlot();
        return s == null ? -1 : s.id;
    }

    /** Start a slightly curved glide to {@code slotId} lasting about {@code ms}. */
    public void glideTo(int slotId, int ms) {
        double[] to = slotCentre(slotId);
        if (to == null) return;
        double[] cur = gui();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        fromX = cur[0];
        fromY = cur[1];
        toX = to[0] + r.nextDouble(-3.5, 3.5);
        toY = to[1] + r.nextDouble(-3.5, 3.5);
        double dist = Math.hypot(toX - fromX, toY - fromY);
        bulge = r.nextDouble(-0.12, 0.12) * dist;
        dur = Math.max(30, (int) (ms * (0.6 + Math.min(1.0, dist / 120.0) * 0.4))); // a cursor never teleports
        start = System.currentTimeMillis();
        active = true;
    }

    /** Advance the glide (call every frame). @return true once it has arrived. */
    public boolean step() {
        if (!active) return true;
        float t = dur <= 0 ? 1f : Math.min(1f, (System.currentTimeMillis() - start) / (float) dur);
        double e = t * t * (3 - 2 * t);
        double dx = toX - fromX, dy = toY - fromY;
        double len = Math.max(1e-3, Math.hypot(dx, dy));
        double arc = Math.sin(Math.PI * e) * bulge;
        set(fromX + dx * e - dy / len * arc, fromY + dy * e + dx / len * arc);
        if (t >= 1f) active = false;
        return !active;
    }
}
