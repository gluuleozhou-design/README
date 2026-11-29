package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.client.WraithTag;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerListHud.class)
public abstract class PlayerListHudMixin {
    /** The Wraith mark in front of Wraith users' names in the tab list. */
    @Inject(method = "getPlayerName", at = @At("RETURN"), cancellable = true)
    private void wraith$mark(PlayerListEntry entry, CallbackInfoReturnable<Text> cir) {
        WraithClient w = WraithClient.get();
        if (w == null || w.modules() == null || entry.getProfile() == null) return;
        WraithTag tag = w.modules().get(WraithTag.class);
        if (!tag.isUser(entry.getProfile().getId())) return;
        cir.setReturnValue(WraithTag.tagged(cir.getReturnValue()));
    }
}
