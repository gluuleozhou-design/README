package dev.wraith.mixin;

import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Mouse.class)
public interface MouseAccessor {
    @Accessor("x")
    void wraith$setX(double x);

    @Accessor("y")
    void wraith$setY(double y);

    /** Vanilla's own mouse-button handler: Wraith's clicks go through it like a real click. */
    @Invoker("onMouseButton")
    void wraith$onMouseButton(long window, int button, int action, int mods);
}
