package dev.aegis.anticheat.packet;

import dev.aegis.anticheat.packet.ClientAction.DigType;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.entity.Player;

/**
 * Reads one player's packets and groups them into {@link ClientTick}s.
 *
 * <p>All state here is confined to the connection's Netty event loop, so nothing is locked. The handler
 * only observes: every packet continues on its way unchanged, except answers to AEGIS's own pings, which
 * the server has no use for.
 *
 * <h2>Latency compensation</h2>
 * At the end of each server tick a tiny ping packet is written. The client answers pings in the order it
 * processes packets, so an answer proves that everything written before that ping has taken effect. The
 * space between two pings is an <em>epoch</em>. Something sent in epoch {@code e} cannot have affected the
 * client before ping {@code e - 1} is answered, and certainly has once ping {@code e} is. That replaces
 * guesses based on the player's displayed ping.
 */
public final class PacketMonitor extends ChannelDuplexHandler {

    private static final String HANDLER = "aegis_monitor";
    private static final String BEFORE = "packet_handler";

    /** Marks our pings so they are not confused with another plugin's. */
    private static final int PING_PREFIX = 0xAE000000;
    private static final int PING_MASK = 0xFF000000;
    private static final int MAX_UNANSWERED = 1200;
    private static final int LEGACY_AFTER_MOVES = 40;
    private static final double BLOCK_CHANGE_RADIUS = 4.0;

    private final Logger logger;
    private final Consumer<ClientTick> sink;
    private final Channel channel;
    private final int entityId;
    private ChannelHandlerContext context;

    private final ArrayDeque<SentPing> unanswered = new ArrayDeque<>();
    private final ArrayDeque<Impulse> impulses = new ArrayDeque<>();
    private int openEpoch = 1;
    private int ackedEpoch;
    private int ackedServerTick = -1;
    private long ackedPingNanos;

    private ClientTick tick = new ClientTick();
    private boolean tickEndSeen;
    private int movesWithoutTickEnd;
    private boolean confirmingTeleport;
    private double pendingTeleportSpeed;

    private int input;
    private boolean inputKnown;

    private double x;
    private double y;
    private double z;

    private int blockChangeEpoch;
    /** Only the connection's own thread writes this. */
    private volatile int nearbyBlockChanges;
    private int respawnEpoch;
    private int containerEpoch;
    private boolean loggedFailure;

    private record SentPing(int id, int epoch, int serverTick, long nanos) {
    }

    private PacketMonitor(Player player, Channel channel, Consumer<ClientTick> sink, Logger logger) {
        this.logger = logger;
        this.sink = sink;
        this.channel = channel;
        this.entityId = player.getEntityId();
        this.x = player.getX();
        this.y = player.getY();
        this.z = player.getZ();
    }

    /**
     * Starts monitoring a player.
     *
     * @param sink receives every finished tick on the main thread, right after the server handled its packets
     */
    public static PacketMonitor attach(Player player, Consumer<ClientTick> sink, Logger logger) {
        Channel channel = NmsBridge.channel(player);
        PacketMonitor monitor = new PacketMonitor(player, channel, sink, logger);
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(BEFORE) == null) {
                return; // already disconnecting
            }
            if (channel.pipeline().get(HANDLER) != null) {
                channel.pipeline().remove(HANDLER);
            }
            channel.pipeline().addBefore(BEFORE, HANDLER, monitor);
        });
        return monitor;
    }

    /** Stops monitoring and leaves the connection exactly as it was. */
    public void detach() {
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(HANDLER) == this) {
                channel.pipeline().remove(this);
            }
        });
    }

    /** Closes the current epoch. Called once per server tick, from the main thread. */
    public void endServerTick(int serverTick) {
        channel.eventLoop().execute(() -> sendPing(serverTick));
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        context = ctx;
    }

    private void sendPing(int serverTick) {
        // A client that never answers must not grow this queue forever.
        if (context == null || context.isRemoved() || unanswered.size() >= MAX_UNANSWERED) {
            return;
        }
        int id = PING_PREFIX | (openEpoch & ~PING_MASK);
        unanswered.add(new SentPing(id, openEpoch, serverTick, System.nanoTime()));
        openEpoch++;
        context.writeAndFlush(NmsBridge.newPing(id));
    }

    // ---- client to server --------------------------------------------------------------------------

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object packet) throws Exception {
        PacketKind kind = NmsBridge.kindOf(packet);
        if (kind == null) {
            super.channelRead(ctx, packet);
            return;
        }
        boolean endOfTick = false;
        try {
            if (kind == PacketKind.PONG && acknowledge(NmsBridge.pongId(packet))) {
                return;
            }
            endOfTick = readInbound(kind, packet);
        } catch (Throwable t) {
            reportOnce(t);
        }
        // The server queues its own handling first, so a finished tick is analysed after it took effect.
        super.channelRead(ctx, packet);
        if (endOfTick) {
            closeTick();
        }
    }

    private boolean readInbound(PacketKind kind, Object packet) throws Throwable {
        boolean afterMovement = tick.movePackets > 0;
        switch (kind) {
            case MOVE -> {
                return readMove(packet);
            }
            case TICK_END -> {
                tickEndSeen = true;
                return true;
            }
            case ACCEPT_TELEPORT -> confirmingTeleport = true;
            case INTERACT -> {
                if (NmsBridge.isAttack(packet)) {
                    tick.add(new ClientAction.Attack(NmsBridge.interactEntityId(packet), afterMovement));
                }
            }
            case SWING -> tick.add(new ClientAction.Swing(afterMovement));
            case PLAYER_ACTION -> {
                ClientAction.Dig dig = NmsBridge.readDig(packet, afterMovement);
                if (dig.type() != DigType.OTHER) {
                    tick.add(dig);
                }
            }
            case PLAYER_COMMAND -> tick.add(new ClientAction.Command(NmsBridge.readCommand(packet), afterMovement));
            case PLAYER_INPUT -> {
                input = NmsBridge.readInput(packet);
                inputKnown = true;
            }
            case USE_ITEM_ON -> tick.add(NmsBridge.readUseOn(packet, afterMovement));
            case USE_ITEM -> tick.add(new ClientAction.UseItem(afterMovement));
            case SET_CARRIED_ITEM -> tick.add(new ClientAction.SelectSlot(NmsBridge.carriedSlot(packet), afterMovement));
            case CONTAINER_CLICK -> tick.add(NmsBridge.readClick(packet, afterMovement));
            case CONTAINER_CLOSE_IN -> containerEpoch = 0;
            default -> {
                // a pong that is not ours
            }
        }
        return false;
    }

    private boolean readMove(Object packet) throws Throwable {
        if (confirmingTeleport && NmsBridge.moveHasPosition(packet)) {
            // The client answers a teleport with its new position before it ticks again. Not a movement.
            confirmingTeleport = false;
            NmsBridge.readTeleportConfirmation(packet, tick);
            tick.teleportSpeed = Math.max(tick.teleportSpeed, pendingTeleportSpeed);
            pendingTeleportSpeed = 0.0;
            x = tick.teleportX;
            y = tick.teleportY;
            z = tick.teleportZ;
            return false;
        }
        NmsBridge.readMove(packet, tick);
        if (tick.hasPosition) {
            x = tick.x;
            y = tick.y;
            z = tick.z;
        }
        if (tickEndSeen) {
            return false;
        }
        // Older clients behind a protocol translator may never mark tick ends: use movement packets instead.
        return ++movesWithoutTickEnd > LEGACY_AFTER_MOVES;
    }

    private boolean acknowledge(int id) {
        if ((id & PING_MASK) != PING_PREFIX) {
            return false;
        }
        for (Iterator<SentPing> it = unanswered.iterator(); it.hasNext(); ) {
            if (it.next().id() == id) {
                SentPing ping;
                do {
                    ping = unanswered.poll();
                } while (ping.id() != id);
                ackedEpoch = ping.epoch();
                ackedServerTick = ping.serverTick();
                ackedPingNanos = ping.nanos();
                break;
            }
        }
        if (!tickEndSeen && movesWithoutTickEnd > LEGACY_AFTER_MOVES && !tick.isEmpty()) {
            closeTick(); // an idle legacy client sends no movement, so do not hold its actions back
        }
        return true;
    }

    private void closeTick() {
        ClientTick finished = tick;
        tick = new ClientTick();
        finished.receivedNanos = System.nanoTime();
        finished.exact = tickEndSeen;
        finished.ackedServerTick = ackedServerTick;
        finished.ackedPingNanos = ackedPingNanos;
        finished.input = input;
        finished.inputKnown = inputKnown;
        finished.blockChangePending = blockChangeEpoch > ackedEpoch;
        finished.containerOpen = containerEpoch != 0 && containerEpoch <= ackedEpoch;
        if (respawnEpoch != 0) {
            if (respawnEpoch <= ackedEpoch) {
                respawnEpoch = 0;
                finished.respawned = true;
            } else {
                finished.worldChangePending = true;
            }
        }
        while (!impulses.isEmpty() && impulses.peek().epoch() <= ackedEpoch) {
            finished.add(impulses.poll()); // certainly in effect now, so this is the last tick it can start in
        }
        for (Impulse impulse : impulses) {
            if (impulse.epoch() - 1 <= ackedEpoch) {
                finished.add(impulse);
            }
        }
        NmsBridge.mainThread().execute(() -> sink.accept(finished));
    }

    // ---- server to client --------------------------------------------------------------------------

    @Override
    public void write(ChannelHandlerContext ctx, Object packet, ChannelPromise promise) throws Exception {
        PacketKind kind = NmsBridge.kindOf(packet);
        if (kind != null) {
            try {
                readOutbound(kind, packet);
            } catch (Throwable t) {
                reportOnce(t);
            }
        }
        super.write(ctx, packet, promise);
    }

    private void readOutbound(PacketKind kind, Object packet) throws Throwable {
        switch (kind) {
            case ENTITY_MOTION -> {
                if (NmsBridge.motionEntityId(packet) == entityId) {
                    impulses.add(NmsBridge.readMotion(packet, openEpoch));
                }
            }
            case EXPLODE -> {
                Impulse push = NmsBridge.readExplosion(packet, openEpoch);
                if (push != null) {
                    impulses.add(push);
                }
            }
            case PLAYER_POSITION -> pendingTeleportSpeed = Math.max(pendingTeleportSpeed, NmsBridge.teleportSpeed(packet));
            case RESPAWN -> {
                respawnEpoch = openEpoch;
                containerEpoch = 0;
                impulses.clear();
            }
            case BLOCK_UPDATE -> {
                if (NmsBridge.blockUpdateNear(packet, x, y, z, BLOCK_CHANGE_RADIUS)) {
                    noteBlockChange();
                }
            }
            case SECTION_UPDATE -> {
                if (NmsBridge.sectionUpdateNear(packet, x, y, z, BLOCK_CHANGE_RADIUS)) {
                    noteBlockChange();
                }
            }
            case OPEN_SCREEN -> containerEpoch = openEpoch;
            case SCREEN_REPLACED -> containerEpoch = 0;
            case BUNDLE -> {
                for (Object inner : NmsBridge.bundledPackets(packet)) {
                    PacketKind innerKind = NmsBridge.kindOf(inner);
                    if (innerKind != null && innerKind != PacketKind.BUNDLE) {
                        readOutbound(innerKind, inner);
                    }
                }
            }
            default -> {
                // not something the server sends
            }
        }
    }

    @SuppressWarnings("NonAtomicOperationOnVolatileField")
    private void noteBlockChange() {
        blockChangeEpoch = openEpoch;
        nearbyBlockChanges++;
    }

    /** How many block changes near the player the server has sent so far. Safe to read from any thread. */
    public int nearbyBlockChanges() {
        return nearbyBlockChanges;
    }

    /** Monitoring must never break a connection, so failures are logged once and the packet still passes. */
    private void reportOnce(Throwable t) {
        if (!loggedFailure) {
            loggedFailure = true;
            logger.log(Level.WARNING, "Could not read a packet; monitoring continues for other packets.", t);
        }
    }
}
