package dev.wraith.mixin;

import net.minecraft.client.font.BakedGlyph;
import net.minecraft.client.font.FontStorage;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(FontStorage.class)
public interface FontStorageInvoker {
    @Invoker("getBaked")
    BakedGlyph wraith$getBaked(int codePoint);

    @Invoker("getId")
    Identifier wraith$getId();
}
