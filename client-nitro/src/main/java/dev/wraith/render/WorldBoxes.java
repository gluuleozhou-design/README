package dev.wraith.render;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.wraith.WraithClient;
import dev.wraith.module.impl.render.BlockESP;
import dev.wraith.module.impl.render.ESP;
import dev.wraith.util.Log;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws outline boxes in the world, visible through walls, for ESP (box style) and Block ESP.
 * Purely client-side rendering: nothing is sent to the server.
 */
public final class WorldBoxes {
    /** World-space box with an ARGB colour. */
    public record Box3(double x1, double y1, double z1, double x2, double y2, double z2, int color) {}

    /** World-space line with an ARGB colour. */
    public record Line3(double x1, double y1, double z1, double x2, double y2, double z2, int color) {}

    private static final List<Box3> boxes = new ArrayList<>();
    private static final List<Line3> lines = new ArrayList<>();
    private static final List<Box3> fills = new ArrayList<>();
    private static boolean broken, labelsBroken;

    private WorldBoxes() {}

    public static void add(double x1, double y1, double z1, double x2, double y2, double z2, int color) {
        boxes.add(new Box3(x1, y1, z1, x2, y2, z2, color));
    }

    /** A see-through filled box (drawn under the outlines). Keep the colour's alpha low. */
    public static void fill(double x1, double y1, double z1, double x2, double y2, double z2, int color) {
        if ((color >>> 24) > 2) fills.add(new Box3(x1, y1, z1, x2, y2, z2, color));
    }

    /** An outline plus a fill of the same colour at {@code fillAlpha} (0 = outline only). */
    public static void add(double x1, double y1, double z1, double x2, double y2, double z2, int color, float fillAlpha) {
        add(x1, y1, z1, x2, y2, z2, color);
        if (fillAlpha > 0.005f) fill(x1, y1, z1, x2, y2, z2, dev.wraith.util.ColorUtil.withAlpha(color, fillAlpha * ((color >>> 24) / 255f)));
    }

    public static void line(double x1, double y1, double z1, double x2, double y2, double z2, int color) {
        lines.add(new Line3(x1, y1, z1, x2, y2, z2, color));
    }

    /** Registered on Fabric's world render event. */
    public static void render(WorldRenderContext ctx) {
        WraithClient w = WraithClient.get();
        if (w == null) return;
        dev.wraith.util.Compat.worldRender++;
        if (!broken) drawAll(w, ctx);
        // Freelook's captures: the screenshot, with the world (and these boxes and labels) drawn
        try {
            dev.wraith.module.impl.render.Freelook.afterWorld();
        } catch (Throwable t) {
            Log.error("Base Finder's capture failed", t);
            dev.wraith.module.impl.render.Freelook.abortCapture();
        }
    }

    private static void drawAll(WraithClient w, WorldRenderContext ctx) {
        boxes.clear();
        lines.clear();
        fills.clear();
        WorldLabels.clear();
        float td = ctx.tickCounter().getTickDelta(true);
        w.modules().get(ESP.class).collectBoxes(td);
        w.modules().get(BlockESP.class).collectBoxes(ctx.camera());
        w.modules().get(dev.wraith.module.impl.render.BaseFinder.class).collectBoxes(ctx.camera());
        w.modules().get(dev.wraith.module.impl.render.BlockTracker.class).collectBoxes(ctx.camera());
        w.modules().get(dev.wraith.module.impl.render.Tracers.class).collect(ctx.camera(), td);
        w.modules().get(dev.wraith.module.impl.render.BlockHighlight.class).collect();
        w.modules().get(dev.wraith.module.impl.combat.CrystalBot.class).collectBoxes();
        w.modules().get(dev.wraith.module.impl.combat.PopCounter.class).collectLabels();
        w.modules().get(dev.wraith.module.impl.mace.AutoMace.class).collectLabels();
        if (!boxes.isEmpty() || !lines.isEmpty() || !fills.isEmpty()) {
            try {
                draw(ctx);
            } catch (Throwable t) {
                broken = true;
                Log.error("World box rendering failed and was turned off", t);
            }
        }
        if (!WorldLabels.isEmpty() && !labelsBroken) {
            try {
                WorldLabels.draw(ctx.camera(), ctx.matrixStack() != null ? ctx.matrixStack() : new MatrixStack());
            } catch (Throwable t) {
                labelsBroken = true;
                WorldLabels.clear();
                Log.error("World label rendering failed and was turned off", t);
            }
        }
    }

    private static void draw(WorldRenderContext ctx) {
        Vec3d cam = ctx.camera().getPos();
        MatrixStack ms = ctx.matrixStack() != null ? ctx.matrixStack() : new MatrixStack();
        ms.push();
        ms.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = ms.peek().getPositionMatrix();

        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        if (!fills.isEmpty()) {
            RenderSystem.depthMask(false);
            BufferBuilder q = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            for (Box3 x : fills) faces(q, m, x);
            BuiltBuffer bq = q.endNullable();
            if (bq != null) BufferRenderer.drawWithGlobalProgram(bq);
            RenderSystem.depthMask(true);
        }
        RenderSystem.lineWidth(2f);
        BufferBuilder b = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
        for (Box3 x : boxes) edges(b, m, x);
        for (Line3 l : lines) line(b, m, l.x1(), l.y1(), l.z1(), l.x2(), l.y2(), l.z2(), l.color());
        BuiltBuffer built = b.endNullable();
        if (built != null) BufferRenderer.drawWithGlobalProgram(built);
        RenderSystem.lineWidth(1f);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        ms.pop();
    }

    private static void faces(BufferBuilder b, Matrix4f m, Box3 x) {
        float x1 = (float) x.x1(), y1 = (float) x.y1(), z1 = (float) x.z1(), x2 = (float) x.x2(), y2 = (float) x.y2(), z2 = (float) x.z2();
        int c = x.color();
        // bottom, top, north, south, west, east
        quad(b, m, c, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2);
        quad(b, m, c, x1, y2, z1, x1, y2, z2, x2, y2, z2, x2, y2, z1);
        quad(b, m, c, x1, y1, z1, x1, y2, z1, x2, y2, z1, x2, y1, z1);
        quad(b, m, c, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2);
        quad(b, m, c, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1);
        quad(b, m, c, x2, y1, z1, x2, y2, z1, x2, y2, z2, x2, y1, z2);
    }

    private static void quad(BufferBuilder b, Matrix4f m, int c, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz) {
        b.vertex(m, ax, ay, az).color(c);
        b.vertex(m, bx, by, bz).color(c);
        b.vertex(m, cx, cy, cz).color(c);
        b.vertex(m, dx, dy, dz).color(c);
    }

    private static void line(BufferBuilder b, Matrix4f m, double x1, double y1, double z1, double x2, double y2, double z2, int c) {
        b.vertex(m, (float) x1, (float) y1, (float) z1).color(c);
        b.vertex(m, (float) x2, (float) y2, (float) z2).color(c);
    }

    private static void edges(BufferBuilder b, Matrix4f m, Box3 x) {
        int c = x.color();
        double a = x.x1(), d = x.x2(), y1 = x.y1(), y2 = x.y2(), z1 = x.z1(), z2 = x.z2();
        // bottom
        line(b, m, a, y1, z1, d, y1, z1, c);
        line(b, m, d, y1, z1, d, y1, z2, c);
        line(b, m, d, y1, z2, a, y1, z2, c);
        line(b, m, a, y1, z2, a, y1, z1, c);
        // top
        line(b, m, a, y2, z1, d, y2, z1, c);
        line(b, m, d, y2, z1, d, y2, z2, c);
        line(b, m, d, y2, z2, a, y2, z2, c);
        line(b, m, a, y2, z2, a, y2, z1, c);
        // verticals
        line(b, m, a, y1, z1, a, y2, z1, c);
        line(b, m, d, y1, z1, d, y2, z1, c);
        line(b, m, d, y1, z2, d, y2, z2, c);
        line(b, m, a, y1, z2, a, y2, z2, c);
    }
}
