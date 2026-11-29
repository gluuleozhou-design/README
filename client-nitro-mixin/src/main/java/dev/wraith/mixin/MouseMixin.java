package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.combat.ClickRouter;
import dev.wraith.combat.Input;
import net.minecraft.client.Mouse;
import net.minecraft.client.option.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public abstract class MouseMixin {
    @Inject(method = "onMouseButton", at = @At("HEAD"), cancellable = true)
    private void wraith$onMouseButton(long window, int button, int action, int mods, CallbackInfo ci) {
        Input.clearSwallow();
        if (Input.synthetic()) return; // one of Wraith's own clicks: vanilla handles it like any click
        WraithClient wraith = WraithClient.get();
        if (wraith == null) return;
        dev.wraith.util.Compat.mouseHook++;
        // An automated inventory run is in progress: hold the player's clicks back (releases still go through).
        if (action != org.lwjgl.glfw.GLFW.GLFW_RELEASE && dev.wraith.combat.InventoryGate.inputBlocked()) {
            ci.cancel();
            return;
        }
        wraith.keybinds().onMouse(window, button, action);
        // Freelook: while flying your attack and use clicks go through Base Finder's finds or do nothing,
        // and any click during a capture cancels it (releases still go through)
        var mc = net.minecraft.client.MinecraftClient.getInstance();
        if (action == org.lwjgl.glfw.GLFW.GLFW_PRESS && mc.currentScreen == null) {
            boolean attack = mc.options.attackKey.matchesMouse(button);
            if ((attack || mc.options.useKey.matchesMouse(button)) && dev.wraith.module.impl.render.Freelook.handleClick(attack)) {
                ci.cancel();
                return;
            }
            dev.wraith.module.impl.render.Freelook.inputDuringCapture();
        }
        // Anchor triggers and Attribute Swap can take over your click: it still goes through
        // Minecraft's handler (everything listening to input hears it), vanilla just doesn't act on it.
        KeyBinding taken = ClickRouter.onMouse(button, action);
        if (taken != null) Input.swallowNext(taken);
    }

    /** Freelook: mouse movement turns the free camera (see EntityMixin), only while vanilla applies it. */
    @Inject(method = "updateMouse", at = @At("HEAD"))
    private void wraith$mouseLookStart(double timeDelta, CallbackInfo ci) {
        dev.wraith.module.impl.render.Freelook.setInMouse(true);
    }

    @Inject(method = "updateMouse", at = @At("RETURN"))
    private void wraith$mouseLookEnd(double timeDelta, CallbackInfo ci) {
        dev.wraith.module.impl.render.Freelook.setInMouse(false);
    }

    @Inject(method = "onMouseButton", at = @At("TAIL"))
    private void wraith$afterMouseButton(long window, int button, int action, int mods, CallbackInfo ci) {
        Input.applySwallow();
    }
}
