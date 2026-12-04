package dev.wraith.hook;

import dev.wraith.WraithClient;
import dev.wraith.bases.BaseScanner;
import dev.wraith.module.impl.combat.AutoPearlCrystal;
import dev.wraith.module.impl.combat.AutoTotem;
import dev.wraith.module.impl.combat.HoverTotem;
import dev.wraith.module.impl.combat.PopCounter;
import dev.wraith.module.impl.render.Freelook;
import dev.wraith.util.ChunkScan;
import dev.wraith.util.Log;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket;
import net.minecraft.util.math.BlockPos;

/**
 * The reflect edition's packet hook, in place of {@code ClientPlayNetworkHandlerMixin}.
 * <p>
 * On join, a Netty handler is inserted into the connection's pipeline just before Minecraft's own
 * packet handler. It reads the incoming packets Base Finder, the totem-pop counter and Block ESP
 * care about, and drops chunk-unload packets while "remember chunks" is on (the old
 * {@code onUnloadChunk} cancel). Game-thread work is queued onto the client with
 * {@link MinecraftClient#execute}: reads that must run <em>before</em> Minecraft applies the packet
 * (the old {@code HEAD}) are queued before the packet is forwarded, and reads that must run
 * <em>after</em> (the old {@code TAIL}) are queued after, so the ordering matches the mixin.
 */
public final class PacketHook {
    private PacketHook() {}

    private static final String MC_HANDLER = "packet_handler"; // the name Minecraft gives its own handler
    private static final String OUR_HANDLER = "wraith_inbound";

    /** Inserts the handler into a freshly joined connection's pipeline. */
    public static void onJoin(ClientPlayNetworkHandler handler) {
        try {
            ClientConnection connection = handler.getConnection();
            Channel channel = Accessors.channel(connection);
            if (channel == null) return;
            if (channel.pipeline().get(OUR_HANDLER) != null) return;
            if (channel.pipeline().get(MC_HANDLER) != null) {
                channel.pipeline().addBefore(MC_HANDLER, OUR_HANDLER, new Inbound());
            }
            Log.info("Wraith packet hook installed on the connection");
        } catch (Throwable t) {
            Log.error("Couldn't install the packet hook; Base Finder packet reads are off this session", t);
            dev.wraith.util.Health.problem("Packet reads (Base Finder)", "the packet hook couldn't join the connection: " + t);
        }
    }

    private static final class Inbound extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            // Remember chunks: swallow the unload so Minecraft keeps the chunk as last seen.
            if (msg instanceof UnloadChunkS2CPacket && Freelook.remembersChunks()) return;

            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null) {
                // HEAD-equivalent: before Minecraft applies the packet.
                if (msg instanceof ChunkDataS2CPacket p) {
                    mc.execute(() -> BaseScanner.capturePacket(p));
                } else if (msg instanceof EntityStatusS2CPacket p) {
                    mc.execute(() -> onEntityStatus(mc, p));
                }
            }

            ctx.fireChannelRead(msg); // forward (queues Minecraft's own apply)

            if (mc != null) {
                // TAIL-equivalent: after Minecraft has applied the packet.
                if (msg instanceof ChunkDataS2CPacket p) {
                    mc.execute(() -> ChunkScan.markDirty(p.getChunkX(), p.getChunkZ()));
                } else if (msg instanceof BlockUpdateS2CPacket p) {
                    mc.execute(() -> {
                        BlockPos pos = p.getPos();
                        ChunkScan.markDirty(pos.getX() >> 4, pos.getZ() >> 4);
                        BaseScanner.noteUpdate(pos);
                        BaseScanner.noteActivity(pos.getX() >> 4, pos.getZ() >> 4);
                    });
                } else if (msg instanceof BlockEntityUpdateS2CPacket p) {
                    mc.execute(() -> {
                        BlockPos pos = p.getPos();
                        BaseScanner.noteUpdate(pos);
                        ChunkScan.markDirty(pos.getX() >> 4, pos.getZ() >> 4);
                    });
                } else if (msg instanceof ChunkDeltaUpdateS2CPacket p) {
                    mc.execute(() -> {
                        boolean[] done = {false};
                        p.visitUpdates((pos, state) -> {
                            if (!(pos instanceof BlockPos b)) return;
                            BaseScanner.noteUpdate(b);
                            if (!done[0]) {
                                done[0] = true;
                                ChunkScan.markDirty(b.getX() >> 4, b.getZ() >> 4);
                                BaseScanner.noteActivity(b.getX() >> 4, b.getZ() >> 4);
                            }
                        });
                    });
                }
            }
        }
    }

    /** Status 35 is a totem pop; it arrives before the inventory update that removes the totem. */
    private static void onEntityStatus(MinecraftClient mc, EntityStatusS2CPacket packet) {
        if (mc.world == null || mc.player == null || packet.getStatus() != 35) return;
        WraithClient wraith = WraithClient.get();
        if (wraith == null) return;
        Entity popped = packet.getEntity(mc.world);
        if (popped instanceof PlayerEntity other && popped != mc.player) {
            wraith.modules().get(PopCounter.class).onPop(other);
            return;
        }
        if (popped != mc.player) return;
        wraith.modules().get(AutoTotem.class).onTotemPop();
        dev.wraith.model.Sense.onSelfPop();
        wraith.modules().get(HoverTotem.class).onTotemPop();
        wraith.modules().get(AutoPearlCrystal.class).onSelfPop();
    }
}
