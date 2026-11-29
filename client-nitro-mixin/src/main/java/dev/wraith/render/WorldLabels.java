package dev.wraith.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Text labels floating in the world (like name tags): always facing you, drawn through walls, and
 * kept a readable size however far away they are. Base Finder puts one over each base.
 * Purely client-side rendering.
 */
public final class WorldLabels {
    /** A label: where, its lines (the first in {@code color}, the rest grey). */
    public record Label(double x, double y, double z, String[] lines, int color) {}

    private static final List<Label> LABELS = new ArrayList<>();

    private WorldLabels() {}

    public static void add(double x, double y, double z, int color, String... lines) { LABELS.add(new Label(x, y, z, lines, color)); }

    static void clear() { LABELS.clear(); }

    static boolean isEmpty() { return LABELS.isEmpty(); }

    /** Draws and clears the labels collected this frame. {@code ms}: the world's matrix stack (camera at the origin). */
    static void draw(Camera cam, MatrixStack ms) {
        if (LABELS.isEmpty()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        TextRenderer tr = mc.textRenderer;
        VertexConsumerProvider.Immediate imm = mc.getBufferBuilders().getEntityVertexConsumers();
        Vec3d c = cam.getPos();
        int lineH = tr.fontHeight + 1;
        for (Label l : LABELS) {
            double dx = l.x() - c.x, dy = l.y() - c.y, dz = l.z() - c.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            // a fixed size on screen: grows with distance (pulled in to 64 blocks so the depth buffer and
            // far plane never clip it), never smaller than up close
            double shown = Math.min(dist, 64.0);
            double k = shown / Math.max(dist, 1e-3);
            float scale = (float) (0.0055 * Math.max(4.0, shown));
            ms.push();
            ms.translate(dx * k, dy * k, dz * k);
            ms.multiply(cam.getRotation());
            ms.scale(scale, -scale, scale);
            Matrix4f m = (Matrix4f) ms.peek().getPositionMatrix();
            float top = -(l.lines().length * lineH) / 2f;
            for (int i = 0; i < l.lines().length; i++) {
                String s = l.lines()[i];
                if (s == null || s.isEmpty()) continue;
                float w = tr.getWidth(s);
                int col = i == 0 ? (l.color() | 0xFF000000) : 0xFFD8DCE4;
                tr.draw(s, -w / 2f, top + i * lineH, col, false, m, imm, TextRenderer.TextLayerType.SEE_THROUGH, 0x66000000, 0xF000F0);
            }
            ms.pop();
        }
        imm.draw();
        LABELS.clear();
    }
}
