package dev.aegis.anticheat.packet;

import dev.aegis.anticheat.packet.ClientAction.CommandType;
import dev.aegis.anticheat.packet.ClientAction.DigType;
import io.netty.channel.Channel;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * The only class that touches Minecraft internals.
 *
 * <p>Paper 1.21.4 runs on Mojang names, so the few accessors AEGIS needs are bound once, by name, when
 * this class loads. That keeps the build free of server internals and packet libraries. If a name is
 * missing the class fails to initialise and the plugin refuses to start with a clear message, instead
 * of misreading packets on an unsupported version. The handles are {@code static final}, so the JIT
 * inlines them like ordinary calls.
 */
public final class NmsBridge {

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();
    private static final String GAME = "net.minecraft.network.protocol.game.";
    private static final String COMMON = "net.minecraft.network.protocol.common.";

    private static final Map<Class<?>, PacketKind> KINDS = new IdentityHashMap<>();

    private static final MethodHandle MOVE_X;
    private static final MethodHandle MOVE_Y;
    private static final MethodHandle MOVE_Z;
    private static final MethodHandle MOVE_YAW;
    private static final MethodHandle MOVE_PITCH;
    private static final MethodHandle MOVE_GROUND;
    private static final MethodHandle MOVE_COLLISION;
    private static final MethodHandle MOVE_HAS_POS;
    private static final MethodHandle MOVE_HAS_ROT;
    private static final MethodHandle PONG_ID;
    private static final MethodHandle NEW_PING;
    private static final MethodHandle INTERACT_ENTITY;
    private static final MethodHandle INTERACT_IS_ATTACK;
    private static final MethodHandle ACTION_TYPE;
    private static final MethodHandle ACTION_POS;
    private static final MethodHandle COMMAND_TYPE;
    private static final MethodHandle INPUT;
    private static final MethodHandle INPUT_FORWARD;
    private static final MethodHandle INPUT_BACKWARD;
    private static final MethodHandle INPUT_LEFT;
    private static final MethodHandle INPUT_RIGHT;
    private static final MethodHandle INPUT_JUMP;
    private static final MethodHandle INPUT_SHIFT;
    private static final MethodHandle USE_ON_HIT;
    private static final MethodHandle HIT_LOCATION;
    private static final MethodHandle HIT_POS;
    private static final MethodHandle HIT_FACE;
    private static final MethodHandle HIT_INSIDE;
    private static final MethodHandle CARRIED_SLOT;
    private static final MethodHandle CLICK_CONTAINER;
    private static final MethodHandle CLICK_SLOT;
    private static final MethodHandle MOTION_ID;
    private static final MethodHandle MOTION_X;
    private static final MethodHandle MOTION_Y;
    private static final MethodHandle MOTION_Z;
    private static final MethodHandle EXPLODE_KNOCKBACK;
    private static final MethodHandle POSITION_CHANGE;
    private static final MethodHandle CHANGE_DELTA;
    private static final MethodHandle BLOCK_UPDATE_POS;
    private static final MethodHandle SECTION_UPDATE_POS;
    private static final MethodHandle BUNDLE_PACKETS;
    private static final MethodHandle VEC_X;
    private static final MethodHandle VEC_Y;
    private static final MethodHandle VEC_Z;
    private static final MethodHandle POS_X;
    private static final MethodHandle POS_Y;
    private static final MethodHandle POS_Z;
    private static final MethodHandle PLAYER_HANDLE;
    private static final MethodHandle PLAYER_CONNECTION;
    private static final MethodHandle NETWORK_CONNECTION;
    private static final MethodHandle CHANNEL;
    private static final MethodHandle WORLD_HANDLE;
    private static final MethodHandle ENTITY_BY_ID;
    private static final MethodHandle BUKKIT_ENTITY;

    private static final DigType[] DIG_TYPES;
    private static final CommandType[] COMMAND_TYPES;

    static {
        try {
            Class<?> move = game("ServerboundMovePlayerPacket", null);
            for (String kind : new String[] {"Pos", "PosRot", "Rot", "StatusOnly"}) {
                KINDS.put(type(GAME + "ServerboundMovePlayerPacket$" + kind), PacketKind.MOVE);
            }
            MOVE_X = LOOKUP.findVirtual(move, "getX", MethodType.methodType(double.class, double.class))
                .asType(MethodType.methodType(double.class, Object.class, double.class));
            MOVE_Y = LOOKUP.findVirtual(move, "getY", MethodType.methodType(double.class, double.class))
                .asType(MethodType.methodType(double.class, Object.class, double.class));
            MOVE_Z = LOOKUP.findVirtual(move, "getZ", MethodType.methodType(double.class, double.class))
                .asType(MethodType.methodType(double.class, Object.class, double.class));
            MOVE_YAW = LOOKUP.findVirtual(move, "getYRot", MethodType.methodType(float.class, float.class))
                .asType(MethodType.methodType(float.class, Object.class, float.class));
            MOVE_PITCH = LOOKUP.findVirtual(move, "getXRot", MethodType.methodType(float.class, float.class))
                .asType(MethodType.methodType(float.class, Object.class, float.class));
            MOVE_GROUND = getter(move, "isOnGround", boolean.class);
            MOVE_COLLISION = getter(move, "horizontalCollision", boolean.class);
            MOVE_HAS_POS = getter(move, "hasPosition", boolean.class);
            MOVE_HAS_ROT = getter(move, "hasRotation", boolean.class);

            game("ServerboundAcceptTeleportationPacket", PacketKind.ACCEPT_TELEPORT);
            game("ServerboundClientTickEndPacket", PacketKind.TICK_END);
            game("ServerboundSwingPacket", PacketKind.SWING);
            game("ServerboundUseItemPacket", PacketKind.USE_ITEM);
            game("ServerboundContainerClosePacket", PacketKind.CONTAINER_CLOSE_IN);

            Class<?> pong = type(COMMON + "ServerboundPongPacket");
            KINDS.put(pong, PacketKind.PONG);
            PONG_ID = getter(pong, "getId", int.class);
            NEW_PING = LOOKUP.findConstructor(type(COMMON + "ClientboundPingPacket"),
                MethodType.methodType(void.class, int.class))
                .asType(MethodType.methodType(Object.class, int.class));

            Class<?> interact = game("ServerboundInteractPacket", PacketKind.INTERACT);
            INTERACT_ENTITY = getter(interact, "getEntityId", int.class);
            INTERACT_IS_ATTACK = getter(interact, "isAttack", boolean.class);

            Class<?> blockPos = type("net.minecraft.core.BlockPos");
            Class<?> digAction = type(GAME + "ServerboundPlayerActionPacket$Action");
            Class<?> dig = game("ServerboundPlayerActionPacket", PacketKind.PLAYER_ACTION);
            ACTION_TYPE = getter(dig, "getAction", digAction, Enum.class);
            ACTION_POS = getter(dig, "getPos", blockPos, Object.class);
            DIG_TYPES = mirror(digAction, DigType.class, DigType.OTHER);

            Class<?> commandAction = type(GAME + "ServerboundPlayerCommandPacket$Action");
            Class<?> command = game("ServerboundPlayerCommandPacket", PacketKind.PLAYER_COMMAND);
            COMMAND_TYPE = getter(command, "getAction", commandAction, Enum.class);
            COMMAND_TYPES = mirror(commandAction, CommandType.class, CommandType.OTHER);

            Class<?> input = type("net.minecraft.world.entity.player.Input");
            INPUT = getter(game("ServerboundPlayerInputPacket", PacketKind.PLAYER_INPUT), "input", input, Object.class);
            INPUT_FORWARD = getter(input, "forward", boolean.class);
            INPUT_BACKWARD = getter(input, "backward", boolean.class);
            INPUT_LEFT = getter(input, "left", boolean.class);
            INPUT_RIGHT = getter(input, "right", boolean.class);
            INPUT_JUMP = getter(input, "jump", boolean.class);
            INPUT_SHIFT = getter(input, "shift", boolean.class);

            Class<?> vec3 = type("net.minecraft.world.phys.Vec3");
            Class<?> hit = type("net.minecraft.world.phys.BlockHitResult");
            USE_ON_HIT = getter(game("ServerboundUseItemOnPacket", PacketKind.USE_ITEM_ON), "getHitResult", hit, Object.class);
            HIT_LOCATION = getter(hit, "getLocation", vec3, Object.class);
            HIT_POS = getter(hit, "getBlockPos", blockPos, Object.class);
            HIT_FACE = getter(hit, "getDirection", type("net.minecraft.core.Direction"), Enum.class);
            HIT_INSIDE = getter(hit, "isInside", boolean.class);

            CARRIED_SLOT = getter(game("ServerboundSetCarriedItemPacket", PacketKind.SET_CARRIED_ITEM), "getSlot", int.class);
            Class<?> click = game("ServerboundContainerClickPacket", PacketKind.CONTAINER_CLICK);
            CLICK_CONTAINER = getter(click, "getContainerId", int.class);
            CLICK_SLOT = getter(click, "getSlotNum", int.class);

            Class<?> motion = game("ClientboundSetEntityMotionPacket", PacketKind.ENTITY_MOTION);
            MOTION_ID = getter(motion, "getId", int.class);
            MOTION_X = getter(motion, "getXa", double.class);
            MOTION_Y = getter(motion, "getYa", double.class);
            MOTION_Z = getter(motion, "getZa", double.class);
            EXPLODE_KNOCKBACK = getter(game("ClientboundExplodePacket", PacketKind.EXPLODE), "playerKnockback",
                Optional.class);

            Class<?> change = type("net.minecraft.world.entity.PositionMoveRotation");
            POSITION_CHANGE = getter(game("ClientboundPlayerPositionPacket", PacketKind.PLAYER_POSITION), "change",
                change, Object.class);
            CHANGE_DELTA = getter(change, "deltaMovement", vec3, Object.class);

            game("ClientboundRespawnPacket", PacketKind.RESPAWN);
            BLOCK_UPDATE_POS = getter(game("ClientboundBlockUpdatePacket", PacketKind.BLOCK_UPDATE), "getPos",
                blockPos, Object.class);
            // The section position has no public accessor, so this one field needs a private lookup.
            Class<?> section = game("ClientboundSectionBlocksUpdatePacket", PacketKind.SECTION_UPDATE);
            SECTION_UPDATE_POS = MethodHandles.privateLookupIn(section, MethodHandles.lookup())
                .findGetter(section, "sectionPos", type("net.minecraft.core.SectionPos"))
                .asType(MethodType.methodType(Object.class, Object.class));
            game("ClientboundOpenScreenPacket", PacketKind.OPEN_SCREEN);
            for (String replaced : new String[] {"ClientboundContainerClosePacket", "ClientboundOpenBookPacket",
                "ClientboundOpenSignEditorPacket", "ClientboundHorseScreenOpenPacket"}) {
                game(replaced, PacketKind.SCREEN_REPLACED);
            }
            Class<?> bundle = game("ClientboundBundlePacket", PacketKind.BUNDLE);
            BUNDLE_PACKETS = getter(bundle, "subPackets", Iterable.class);

            VEC_X = getter(vec3, "x", double.class);
            VEC_Y = getter(vec3, "y", double.class);
            VEC_Z = getter(vec3, "z", double.class);
            Class<?> vec3i = type("net.minecraft.core.Vec3i");
            POS_X = getter(vec3i, "getX", int.class);
            POS_Y = getter(vec3i, "getY", int.class);
            POS_Z = getter(vec3i, "getZ", int.class);

            Class<?> serverPlayer = type("net.minecraft.server.level.ServerPlayer");
            Class<?> gameListener = type("net.minecraft.server.network.ServerGamePacketListenerImpl");
            Class<?> commonListener = type("net.minecraft.server.network.ServerCommonPacketListenerImpl");
            Class<?> connection = type("net.minecraft.network.Connection");
            PLAYER_HANDLE = getter(type("org.bukkit.craftbukkit.entity.CraftPlayer"), "getHandle", serverPlayer, Object.class);
            PLAYER_CONNECTION = field(serverPlayer, "connection", gameListener);
            NETWORK_CONNECTION = field(commonListener, "connection", connection);
            CHANNEL = LOOKUP.findGetter(connection, "channel", Channel.class)
                .asType(MethodType.methodType(Channel.class, Object.class));

            Class<?> entity = type("net.minecraft.world.entity.Entity");
            WORLD_HANDLE = getter(type("org.bukkit.craftbukkit.CraftWorld"), "getHandle",
                type("net.minecraft.server.level.ServerLevel"), Object.class);
            ENTITY_BY_ID = LOOKUP.findVirtual(type("net.minecraft.world.level.Level"), "getEntity",
                MethodType.methodType(entity, int.class))
                .asType(MethodType.methodType(Object.class, Object.class, int.class));
            BUKKIT_ENTITY = getter(entity, "getBukkitEntity", type("org.bukkit.craftbukkit.entity.CraftEntity"), Entity.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private NmsBridge() {
    }

    /** Forces the bindings to load. Throws a {@link LinkageError} on an unsupported server version. */
    public static void verify() {
        mainThread();
    }

    // ---- server objects ----------------------------------------------------------------------------

    /**
     * The server's own packet queue. Work submitted here from a player's Netty thread runs on the main
     * thread directly after the packets that player sent before it.
     */
    static Executor mainThread() {
        return ServerExecutor.INSTANCE;
    }

    private static final class ServerExecutor {
        static final Executor INSTANCE;

        static {
            try {
                Object craftServer = Bukkit.getServer();
                INSTANCE = (Executor) craftServer.getClass().getMethod("getServer").invoke(craftServer);
            } catch (ReflectiveOperationException e) {
                throw new ExceptionInInitializerError(e);
            }
        }
    }

    static Channel channel(Player player) {
        try {
            Object handle = (Object) PLAYER_HANDLE.invokeExact((Object) player);
            Object listener = (Object) PLAYER_CONNECTION.invokeExact(handle);
            Object connection = (Object) NETWORK_CONNECTION.invokeExact(listener);
            return (Channel) CHANNEL.invokeExact(connection);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** Looks an entity up by its network id, or returns null when it no longer exists. */
    public static Entity entityById(World world, int id) {
        try {
            Object level = (Object) WORLD_HANDLE.invokeExact((Object) world);
            Object entity = (Object) ENTITY_BY_ID.invokeExact(level, id);
            return entity == null ? null : (Entity) BUKKIT_ENTITY.invokeExact(entity);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ---- packets -----------------------------------------------------------------------------------

    static PacketKind kindOf(Object packet) {
        return KINDS.get(packet.getClass());
    }

    static Object newPing(int id) {
        try {
            return (Object) NEW_PING.invokeExact(id);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    static int pongId(Object packet) throws Throwable {
        return (int) PONG_ID.invokeExact(packet);
    }

    static void readMove(Object packet, ClientTick tick) throws Throwable {
        if ((boolean) MOVE_HAS_POS.invokeExact(packet)) {
            tick.hasPosition = true;
            tick.x = (double) MOVE_X.invokeExact(packet, 0.0);
            tick.y = (double) MOVE_Y.invokeExact(packet, 0.0);
            tick.z = (double) MOVE_Z.invokeExact(packet, 0.0);
        }
        if ((boolean) MOVE_HAS_ROT.invokeExact(packet)) {
            tick.hasRotation = true;
            tick.yaw = (float) MOVE_YAW.invokeExact(packet, 0.0F);
            tick.pitch = (float) MOVE_PITCH.invokeExact(packet, 0.0F);
        }
        tick.onGround = (boolean) MOVE_GROUND.invokeExact(packet);
        tick.groundClaimed |= tick.onGround;
        tick.horizontalCollision = (boolean) MOVE_COLLISION.invokeExact(packet);
        tick.movePackets++;
    }

    static void readTeleportConfirmation(Object packet, ClientTick tick) throws Throwable {
        tick.teleported = true;
        tick.teleportX = (double) MOVE_X.invokeExact(packet, 0.0);
        tick.teleportY = (double) MOVE_Y.invokeExact(packet, 0.0);
        tick.teleportZ = (double) MOVE_Z.invokeExact(packet, 0.0);
        tick.teleportYaw = (float) MOVE_YAW.invokeExact(packet, 0.0F);
        tick.teleportPitch = (float) MOVE_PITCH.invokeExact(packet, 0.0F);
    }

    static boolean moveHasPosition(Object packet) throws Throwable {
        return (boolean) MOVE_HAS_POS.invokeExact(packet);
    }

    static boolean isAttack(Object packet) throws Throwable {
        return (boolean) INTERACT_IS_ATTACK.invokeExact(packet);
    }

    static int interactEntityId(Object packet) throws Throwable {
        return (int) INTERACT_ENTITY.invokeExact(packet);
    }

    static ClientAction.Dig readDig(Object packet, boolean afterMovement) throws Throwable {
        DigType type = DIG_TYPES[((Enum<?>) ACTION_TYPE.invokeExact(packet)).ordinal()];
        Object pos = (Object) ACTION_POS.invokeExact(packet);
        return new ClientAction.Dig(type, posX(pos), posY(pos), posZ(pos), afterMovement);
    }

    static CommandType readCommand(Object packet) throws Throwable {
        return COMMAND_TYPES[((Enum<?>) COMMAND_TYPE.invokeExact(packet)).ordinal()];
    }

    static int readInput(Object packet) throws Throwable {
        Object input = (Object) INPUT.invokeExact(packet);
        return ((boolean) INPUT_FORWARD.invokeExact(input) ? ClientTick.FORWARD : 0)
            | ((boolean) INPUT_BACKWARD.invokeExact(input) ? ClientTick.BACKWARD : 0)
            | ((boolean) INPUT_LEFT.invokeExact(input) ? ClientTick.LEFT : 0)
            | ((boolean) INPUT_RIGHT.invokeExact(input) ? ClientTick.RIGHT : 0)
            | ((boolean) INPUT_JUMP.invokeExact(input) ? ClientTick.JUMP : 0)
            | ((boolean) INPUT_SHIFT.invokeExact(input) ? ClientTick.SHIFT : 0);
    }

    static ClientAction.UseOnBlock readUseOn(Object packet, boolean afterMovement) throws Throwable {
        Object hit = (Object) USE_ON_HIT.invokeExact(packet);
        Object pos = (Object) HIT_POS.invokeExact(hit);
        Object location = (Object) HIT_LOCATION.invokeExact(hit);
        int face = ((Enum<?>) HIT_FACE.invokeExact(hit)).ordinal();
        return new ClientAction.UseOnBlock(posX(pos), posY(pos), posZ(pos),
            ClientAction.BlockFaceNormal.byOrdinal(face),
            (double) VEC_X.invokeExact(location), (double) VEC_Y.invokeExact(location),
            (double) VEC_Z.invokeExact(location), (boolean) HIT_INSIDE.invokeExact(hit), afterMovement);
    }

    static int carriedSlot(Object packet) throws Throwable {
        return (int) CARRIED_SLOT.invokeExact(packet);
    }

    static ClientAction.InventoryClick readClick(Object packet, boolean afterMovement) throws Throwable {
        return new ClientAction.InventoryClick((int) CLICK_CONTAINER.invokeExact(packet),
            (int) CLICK_SLOT.invokeExact(packet), afterMovement);
    }

    static int motionEntityId(Object packet) throws Throwable {
        return (int) MOTION_ID.invokeExact(packet);
    }

    static Impulse readMotion(Object packet, int epoch) throws Throwable {
        return new Impulse(epoch, (double) MOTION_X.invokeExact(packet), (double) MOTION_Y.invokeExact(packet),
            (double) MOTION_Z.invokeExact(packet), false);
    }

    /** The push an explosion gives this player, or null when it gives none. */
    static Impulse readExplosion(Object packet, int epoch) throws Throwable {
        Optional<?> knockback = (Optional<?>) EXPLODE_KNOCKBACK.invokeExact(packet);
        if (knockback.isEmpty()) {
            return null;
        }
        Object vec = knockback.get();
        return new Impulse(epoch, (double) VEC_X.invokeExact(vec), (double) VEC_Y.invokeExact(vec),
            (double) VEC_Z.invokeExact(vec), true);
    }

    static double teleportSpeed(Object packet) throws Throwable {
        Object change = (Object) POSITION_CHANGE.invokeExact(packet);
        Object delta = (Object) CHANGE_DELTA.invokeExact(change);
        double x = (double) VEC_X.invokeExact(delta);
        double z = (double) VEC_Z.invokeExact(delta);
        return Math.sqrt(x * x + z * z);
    }

    static boolean blockUpdateNear(Object packet, double x, double y, double z, double radius) throws Throwable {
        Object pos = (Object) BLOCK_UPDATE_POS.invokeExact(packet);
        return Math.abs(posX(pos) + 0.5 - x) <= radius && Math.abs(posY(pos) + 0.5 - y) <= radius
            && Math.abs(posZ(pos) + 0.5 - z) <= radius;
    }

    static boolean sectionUpdateNear(Object packet, double x, double y, double z, double radius) throws Throwable {
        Object pos = (Object) SECTION_UPDATE_POS.invokeExact(packet);
        double reach = radius + 8.0;
        return Math.abs(posX(pos) * 16 + 8 - x) <= reach && Math.abs(posY(pos) * 16 + 8 - y) <= reach
            && Math.abs(posZ(pos) * 16 + 8 - z) <= reach;
    }

    static Iterable<?> bundledPackets(Object packet) throws Throwable {
        return (Iterable<?>) BUNDLE_PACKETS.invokeExact(packet);
    }

    private static int posX(Object pos) throws Throwable {
        return (int) POS_X.invokeExact(pos);
    }

    private static int posY(Object pos) throws Throwable {
        return (int) POS_Y.invokeExact(pos);
    }

    private static int posZ(Object pos) throws Throwable {
        return (int) POS_Z.invokeExact(pos);
    }

    // ---- binding helpers ---------------------------------------------------------------------------

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name);
    }

    private static Class<?> game(String name, PacketKind kind) throws ClassNotFoundException {
        Class<?> type = type(GAME + name);
        if (kind != null) {
            KINDS.put(type, kind);
        }
        return type;
    }

    private static MethodHandle getter(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        return getter(owner, name, type, type);
    }

    private static MethodHandle getter(Class<?> owner, String name, Class<?> type, Class<?> exposedAs)
        throws ReflectiveOperationException {
        return LOOKUP.findVirtual(owner, name, MethodType.methodType(type))
            .asType(MethodType.methodType(exposedAs, Object.class));
    }

    private static MethodHandle field(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        return LOOKUP.findGetter(owner, name, type).asType(MethodType.methodType(Object.class, Object.class));
    }

    /** Maps a Minecraft enum's ordinals onto our enum with the same constant names. */
    @SuppressWarnings("unchecked")
    private static <E extends Enum<E>> E[] mirror(Class<?> source, Class<E> target, E fallback) {
        Object[] constants = source.getEnumConstants();
        E[] mapped = (E[]) java.lang.reflect.Array.newInstance(target, constants.length);
        for (int i = 0; i < constants.length; i++) {
            mapped[i] = fallback;
            for (E candidate : target.getEnumConstants()) {
                if (candidate.name().equals(((Enum<?>) constants[i]).name())) {
                    mapped[i] = candidate;
                }
            }
        }
        for (E required : target.getEnumConstants()) {
            if (required != fallback && java.util.Arrays.stream(mapped).noneMatch(m -> m == required)) {
                throw new IllegalStateException(source.getName() + " has no constant " + required.name());
            }
        }
        return mapped;
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof Error error) {
            throw error;
        }
        return t instanceof RuntimeException runtime ? runtime : new IllegalStateException(t);
    }
}
