package dev.wraith.mixin;

import net.minecraft.client.option.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * A binding's queued press count. Wraith hands its presses straight to the binding it means
 * (exactly what pressing that binding's key does), so a press can never land on some other
 * binding that happens to share the key.
 */
@Mixin(KeyBinding.class)
public interface KeyBindingAccessor {
    @Accessor("timesPressed")
    int wraith$getTimesPressed();

    @Accessor("timesPressed")
    void wraith$setTimesPressed(int n);
}
