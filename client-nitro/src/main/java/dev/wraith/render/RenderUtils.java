package dev.wraith.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Scissor clipping and small transform helpers. */
public final class RenderUtils {
    private static final Vector3f TMP_A = new Vector3f();
    private static final Vector3f TMP_B = new Vector3f();

    private RenderUtils() {}

    /**
     * Clips everything drawn until {@link #popScissor} to a rectangle given in the current
     * (possibly scaled or translated) coordinate space. Must not be called inside a batch.
     */
    public static void pushScissor(DrawContext ctx, float x, float y, float w, float h) {
        MatrixStack ms = ctx.getMatrices();
        Matrix4f m = ms.peek().getPositionMatrix();
        m.transformPosition(x, y, 0f, TMP_A);
        m.transformPosition(x + w, y + h, 0f, TMP_B);
        int x1 = (int) Math.floor(Math.min(TMP_A.x, TMP_B.x));
        int y1 = (int) Math.floor(Math.min(TMP_A.y, TMP_B.y));
        int x2 = (int) Math.ceil(Math.max(TMP_A.x, TMP_B.x));
        int y2 = (int) Math.ceil(Math.max(TMP_A.y, TMP_B.y));
        // The rectangle is already in screen space: scissor it with an identity matrix so it
        // is not transformed a second time.
        ms.push();
        ms.loadIdentity();
        ctx.enableScissor(x1, y1, Math.max(x1, x2), Math.max(y1, y2));
        ms.pop();
    }

    public static void popScissor(DrawContext ctx) { ctx.disableScissor(); }

    /** GUI units per physical pixel for the current window. */
    public static float guiScale() {
        return (float) MinecraftClient.getInstance().getWindow().getScaleFactor();
    }
}
