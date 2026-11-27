package harness;

import org.joml.Matrix4f;
import java.util.ArrayDeque;

/** Global state of the preview "game": window, client and the matrix stack. */
public final class H {
    public static net.minecraft.client.MinecraftClient client = new net.minecraft.client.MinecraftClient();
    public static net.minecraft.client.util.Window window = new net.minecraft.client.util.Window();
    public static net.minecraft.client.util.math.MatrixStack MATRICES = new net.minecraft.client.util.math.MatrixStack();
    public static net.minecraft.client.gui.screen.Screen screen;
    public static double scale = 2;
    public static int fw = 1920, fh = 1080, sw = 960, sh = 540;
    private static final ArrayDeque<Matrix4f> STACK = new ArrayDeque<>();
    static { STACK.push(new Matrix4f()); }

    public static void size(int framebufferW, int framebufferH, double guiScale) {
        fw = framebufferW; fh = framebufferH; scale = guiScale;
        sw = (int) Math.ceil(fw / guiScale); sh = (int) Math.ceil(fh / guiScale);
    }

    public static Matrix4f top() { return STACK.peek(); }
    public static void push() { STACK.push(new Matrix4f(STACK.peek())); }
    public static void pop() { if (STACK.size() > 1) STACK.pop(); }
    public static void reset() { STACK.clear(); STACK.push(new Matrix4f()); }
}
