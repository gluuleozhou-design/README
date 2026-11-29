package dev.wraith.mixin;

import dev.wraith.WraithClient;
import net.minecraft.client.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Keyboard.class)
public abstract class KeyboardMixin {
    @Inject(method = "onKey", at = @At("HEAD"), cancellable = true)
    private void wraith$onKey(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        dev.wraith.combat.Input.clearSwallow();
        if (dev.wraith.combat.Input.synthetic()) return; // one of Wraith's own key presses: vanilla handles it like any press
        WraithClient wraith = WraithClient.get();
        if (wraith == null) return;
        dev.wraith.util.Compat.keyHook++;
        dev.wraith.combat.Keys.onRawKey(key, scancode, action); // track keys without a key code (before anything can cancel)
        // An automated inventory run is in progress: hold key presses back (releases still go through).
        if (action != org.lwjgl.glfw.GLFW.GLFW_RELEASE && dev.wraith.combat.InventoryGate.inputBlocked()) {
            ci.cancel();
            return;
        }
        var mc = net.minecraft.client.MinecraftClient.getInstance();
        // Freelook: an attack or use key on the keyboard goes through Base Finder's finds or does nothing
        // while you fly, and any key during a capture cancels it (releases still go through)
        if (action == org.lwjgl.glfw.GLFW.GLFW_PRESS && mc.currentScreen == null) {
            boolean attack = mc.options.attackKey.matchesKey(key, scancode);
            if ((attack || mc.options.useKey.matchesKey(key, scancode)) && dev.wraith.module.impl.render.Freelook.handleClick(attack)) {
                ci.cancel();
                return;
            }
            dev.wraith.module.impl.render.Freelook.inputDuringCapture();
        }
        if (wraith.keybinds().onKey(window, key, action)) {
            ci.cancel();
            return;
        }
        // a held attack or use key repeats: never acted on while flying (the press already decided)
        if (action == org.lwjgl.glfw.GLFW.GLFW_REPEAT && mc.currentScreen == null && dev.wraith.module.impl.render.Freelook.active()
                && (mc.options.attackKey.matchesKey(key, scancode) || mc.options.useKey.matchesKey(key, scancode))) {
            ci.cancel();
            return;
        }
        // your attack/use keybind on a keyboard key: anchor macros and Attribute Swap see it too (and
        // can take it over: the press still goes through, vanilla just doesn't act on it)
        net.minecraft.client.option.KeyBinding taken = dev.wraith.combat.ClickRouter.onKey(key, scancode, action);
        if (taken != null) dev.wraith.combat.Input.swallowNext(taken);
    }

    @Inject(method = "onKey", at = @At("TAIL"))
    private void wraith$afterKey(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        dev.wraith.combat.Input.applySwallow();
    }
}
