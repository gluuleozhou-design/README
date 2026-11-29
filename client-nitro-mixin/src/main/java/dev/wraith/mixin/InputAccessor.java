package dev.wraith.mixin;

import net.minecraft.client.input.Input;
import net.minecraft.util.PlayerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Input.class)
public interface InputAccessor {
    @Accessor("movementForward")
    void wraith$setMovementForward(float f);

    @Accessor("movementSideways")
    void wraith$setMovementSideways(float f);

    @Accessor("playerInput")
    void wraith$setPlayerInput(PlayerInput input);
}
