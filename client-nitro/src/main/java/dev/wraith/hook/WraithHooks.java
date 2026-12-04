package dev.wraith.hook;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.render.ESP;
import dev.wraith.module.impl.render.Freelook;
import dev.wraith.util.Compat;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;

import java.lang.invoke.MethodHandle;

/**
 * The bridge the instrumentation agent's injected calls land in. The agent ({@link dev.wraith.hook.agent})
 * only ever inserts a call to one of these static methods at the head or tail of a Minecraft method;
 * all of the actual logic is here, in ordinary Java, reusing the same modules and the {@link Mapped}
 * name resolver as the rest of the edition. These are the render-pipeline features that have no
 * Fabric event and no reflectable field — Freelook, X-ray, and the glow-outline ESP style. None of
 * them deceive a server; they only change what you see on your own screen.
 * <p>
 * If the agent isn't attached (no {@code -javaagent}), nothing calls these and those features are
 * simply off, while the rest of Wraith runs as a normal mod.
 */
public final class WraithHooks {
    private WraithHooks() {}

    // ------------------------------------------------------------------ frame

    /** MinecraftClient.render HEAD: the per-frame update (also reached from the HUD as a fallback). */
    public static void onFrame() {
        WraithClient w = WraithClient.get();
        if (w == null) return;
        Compat.frameHook++;
        Compat.renderPipeline = true; // only the agent calls this: its hooks are in
        w.onFrame();
    }

    // ------------------------------------------------------------------ ESP (glow-outline style)

    /** MinecraftClient.hasOutline HEAD: {@code if (outline(e)) return true;} */
    public static boolean outline(Entity e) {
        WraithClient w = WraithClient.get();
        return w != null && w.modules() != null && w.modules().get(ESP.class).wantsOutline(e);
    }

    /** Entity.getTeamColorValue HEAD: {@code if (hasOutlineColor(e)) return outlineColor(e);} */
    public static boolean hasOutlineColor(Entity e) {
        WraithClient w = WraithClient.get();
        return w != null && w.modules() != null && w.modules().get(ESP.class).outlineColor(e) != null;
    }

    public static int outlineColor(Entity e) {
        Integer c = WraithClient.get().modules().get(ESP.class).outlineColor(e);
        return c == null ? 0 : c;
    }

    /** Entity.shouldRender(D) HEAD: {@code if (espFar(this, dist)) return true;} */
    public static boolean espFar(Entity e, double distSq) {
        WraithClient w = WraithClient.get();
        return w != null && w.modules() != null && w.modules().get(ESP.class).forceRender(e, distSq);
    }

    // ------------------------------------------------------------------ X-ray

    public static boolean xrayOn() {
        return Freelook.xrayOn();
    }

    /** BlockRenderManager.renderBlock HEAD: {@code if (hideBlock(state, pos)) return;} */
    public static boolean hideBlock(BlockState state, Object pos) {
        return Freelook.hides(state);
    }

    /** BlockRenderManager.renderBlock HEAD: {@code cull = cullFor(cull);} (show all sides while X-ray is on). */
    public static boolean cullFor(boolean cull) {
        return !Freelook.xrayOn() && cull;
    }

    /** EntityRenderDispatcher.shouldRender HEAD: {@code if (hideEntity(e)) return false;} */
    public static boolean hideEntity(Entity e) {
        return Freelook.hidesEntity(e);
    }

    // ------------------------------------------------------------------ Freelook

    /** GameRenderer.renderHand HEAD: {@code if (renderHandCancel()) return;} */
    public static boolean renderHandCancel() {
        return Freelook.cameraActive();
    }

    /** Entity.changeLookDirection HEAD: {@code if (changeLook(this, dx, dy)) return;} */
    public static boolean changeLook(Entity e, double dx, double dy) {
        return Freelook.look(e, dx, dy);
    }

    /** Camera.update TAIL: move the detached freelook camera into place. */
    public static void cameraUpdate(Object camera, float tickDelta) {
        if (!Freelook.cameraActive() || !(camera instanceof Camera c)) return;
        Vec3d p = Freelook.cameraPos(tickDelta);
        cameraSetRotation(c, Freelook.cameraYaw(), Freelook.cameraPitch());
        cameraSetPos(c, p.x, p.y, p.z);
        cameraThirdPerson(c, true);
    }

    /** KeyboardInput.tick TAIL: hold the player still while flying the camera. */
    public static void freelookStill(Object input) {
        if (!Freelook.active()) return;
        InputFields.zeroMovement(input);
    }

    /** Mouse.updateMouse HEAD/TAIL: tell Freelook the look change this frame is from the mouse. */
    public static void inMouse(boolean b) {
        Freelook.setInMouse(b);
    }

    // ------------------------------------------------------------------ Camera reflection (setPos/setRotation/thirdPerson are protected)

    private static MethodHandle setPos, setRotation, thirdPersonSetter;

    private static void cameraSetPos(Camera c, double x, double y, double z) {
        try {
            if (setPos == null) setPos = Mapped.method(Camera.class, Names.CAM_SET_POS[0], Names.CAM_SET_POS[1], Names.CAM_SET_POS[2], Names.CAM_SET_POS[3], double.class, double.class, double.class);
            setPos.invoke(c, x, y, z);
        } catch (Throwable ignored) {
        }
    }

    private static void cameraSetRotation(Camera c, float yaw, float pitch) {
        try {
            if (setRotation == null) setRotation = Mapped.method(Camera.class, Names.CAM_SET_ROTATION[0], Names.CAM_SET_ROTATION[1], Names.CAM_SET_ROTATION[2], Names.CAM_SET_ROTATION[3], float.class, float.class);
            setRotation.invoke(c, yaw, pitch);
        } catch (Throwable ignored) {
        }
    }

    private static void cameraThirdPerson(Camera c, boolean value) {
        try {
            if (thirdPersonSetter == null) thirdPersonSetter = Mapped.setter(Camera.class, Names.CAM_THIRD_PERSON[0], Names.CAM_THIRD_PERSON[1], Names.CAM_THIRD_PERSON[2], Names.CAM_THIRD_PERSON[3]);
            thirdPersonSetter.invoke(c, value);
        } catch (Throwable ignored) {
        }
    }
}
