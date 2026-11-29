package dev.wraith.mixin;

import net.minecraft.client.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Vanilla's own keyboard handler: Wraith's key presses go through it like a real key press. */
@Mixin(Keyboard.class)
public interface KeyboardInvoker {
    @Invoker("onKey")
    void wraith$onKey(long window, int key, int scancode, int action, int modifiers);
}
