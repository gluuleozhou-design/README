package dev.wraith.mixin;

import dev.wraith.WraithClient;
import dev.wraith.module.impl.combat.HoverTotem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
    // Base Finder: note the block entities a chunk packet lists before the chunk is loaded from it (real
    // chests always are, anti-xray's fake ones never). HEAD runs on the network thread first; only the
    // game thread's run counts.
    @Inject(method = "onChunkData", at = @At("HEAD"))
    private void wraith$chunkBlockEntities(net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket packet, CallbackInfo ci) {
        if (MinecraftClient.getInstance().isOnThread()) dev.wraith.bases.BaseScanner.capturePacket(packet);
    }

    // Block ESP / Base Finder: look at a chunk again when the server sends it or changes a block in it.
    // (TAIL only runs once the handler has run on the game thread.)
    @Inject(method = "onChunkData", at = @At("TAIL"))
    private void wraith$chunkData(net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket packet, CallbackInfo ci) {
        if (MinecraftClient.getInstance().isOnThread()) dev.wraith.util.ChunkScan.markDirty(packet.getChunkX(), packet.getChunkZ());
    }

    /**
     * Remember chunks: the server lets go of a chunk once your player is past its view distance;
     * keep it on your side (as it was last seen) instead of dropping it. When you come back the
     * server sends it again and it's replaced; vanilla still clears it once it's past your own
     * render distance.
     */
    @Inject(method = "onUnloadChunk", at = @At("HEAD"), cancellable = true)
    private void wraith$rememberChunk(net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket packet, CallbackInfo ci) {
        if (dev.wraith.module.impl.render.Freelook.remembersChunks()) ci.cancel();
    }

    @Inject(method = "onBlockUpdate", at = @At("TAIL"))
    private void wraith$blockUpdate(net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket packet, CallbackInfo ci) {
        if (!MinecraftClient.getInstance().isOnThread()) return;
        net.minecraft.util.math.BlockPos pos = packet.getPos();
        dev.wraith.util.ChunkScan.markDirty(pos.getX() >> 4, pos.getZ() >> 4);
        dev.wraith.bases.BaseScanner.noteUpdate(pos);
        dev.wraith.bases.BaseScanner.noteActivity(pos.getX() >> 4, pos.getZ() >> 4);
    }

    // Base Finder: a block entity the server sends on its own (Paper sends a crowded chunk's extra
    // signs and spawners this way) is a real one, like those the chunk packet listed.
    @Inject(method = "onBlockEntityUpdate", at = @At("TAIL"))
    private void wraith$blockEntityUpdate(net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket packet, CallbackInfo ci) {
        if (!MinecraftClient.getInstance().isOnThread()) return;
        net.minecraft.util.math.BlockPos pos = packet.getPos();
        dev.wraith.bases.BaseScanner.noteUpdate(pos);
        dev.wraith.util.ChunkScan.markDirty(pos.getX() >> 4, pos.getZ() >> 4);
    }

    @Inject(method = "onChunkDeltaUpdate", at = @At("TAIL"))
    private void wraith$deltaUpdate(net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket packet, CallbackInfo ci) {
        if (!MinecraftClient.getInstance().isOnThread()) return;
        boolean[] done = {false}; // every change in one of these is in the same chunk section
        packet.visitUpdates((pos, state) -> {
            if (!(pos instanceof net.minecraft.util.math.BlockPos b)) return;
            dev.wraith.bases.BaseScanner.noteUpdate(b); // what the server set is real (Base Finder's anti-xray check)
            if (!done[0]) {
                done[0] = true;
                dev.wraith.util.ChunkScan.markDirty(b.getX() >> 4, b.getZ() >> 4);
                dev.wraith.bases.BaseScanner.noteActivity(b.getX() >> 4, b.getZ() >> 4);
            }
        });
    }

    /** Status 35 is the totem pop. It arrives before the inventory update that removes the totem. */
    @Inject(method = "onEntityStatus", at = @At("HEAD"))
    private void wraith$onEntityStatus(EntityStatusS2CPacket packet, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!mc.isOnThread() || mc.world == null || mc.player == null) return; // runs again on the main thread
        if (packet.getStatus() != 35) return;
        WraithClient wraith = WraithClient.get();
        if (wraith == null) return;
        net.minecraft.entity.Entity popped = packet.getEntity(mc.world);
        if (popped instanceof net.minecraft.entity.player.PlayerEntity other && popped != mc.player) {
            wraith.modules().get(dev.wraith.module.impl.combat.PopCounter.class).onPop(other);
            return;
        }
        if (popped != mc.player) return;
        wraith.modules().get(dev.wraith.module.impl.combat.AutoTotem.class).onTotemPop();
        dev.wraith.model.Sense.onSelfPop();
        wraith.modules().get(HoverTotem.class).onTotemPop();
        wraith.modules().get(dev.wraith.module.impl.combat.AutoPearlCrystal.class).onSelfPop();
    }
}
