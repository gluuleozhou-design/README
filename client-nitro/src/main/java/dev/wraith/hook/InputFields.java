package dev.wraith.hook;

import net.minecraft.client.input.Input;
import net.minecraft.util.PlayerInput;

import java.lang.invoke.MethodHandle;

/** Zeroes a vanilla {@link Input}'s movement for Freelook-still (the old {@code InputAccessor} setters). */
final class InputFields {
    private InputFields() {}

    private static MethodHandle fwd, side, playerInput;

    static void zeroMovement(Object input) {
        if (!(input instanceof Input)) return;
        try {
            if (fwd == null) {
                fwd = Mapped.setter(Input.class, Names.IN_MOVEMENT_FORWARD[0], Names.IN_MOVEMENT_FORWARD[1], Names.IN_MOVEMENT_FORWARD[2], Names.IN_MOVEMENT_FORWARD[3]);
                side = Mapped.setter(Input.class, Names.IN_MOVEMENT_SIDEWAYS[0], Names.IN_MOVEMENT_SIDEWAYS[1], Names.IN_MOVEMENT_SIDEWAYS[2], Names.IN_MOVEMENT_SIDEWAYS[3]);
                playerInput = Mapped.setter(Input.class, Names.IN_PLAYER_INPUT[0], Names.IN_PLAYER_INPUT[1], Names.IN_PLAYER_INPUT[2], Names.IN_PLAYER_INPUT[3]);
            }
            fwd.invoke(input, 0f);
            side.invoke(input, 0f);
            playerInput.invoke(input, PlayerInput.DEFAULT);
        } catch (Throwable ignored) {
        }
    }
}
