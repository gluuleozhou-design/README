package dev.aegis.anticheat.packet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Everything one client sent during one of its own game ticks.
 *
 * <p>Since 1.21.2 the client closes every tick with a dedicated packet, so these boundaries are exact
 * and do not depend on ping, jitter or server TPS. Built on the player's Netty thread, then handed to
 * the main thread and never written again.
 */
public final class ClientTick {

    /** Input bits, as reported by the client's own key state. */
    public static final int FORWARD = 1;
    public static final int BACKWARD = 1 << 1;
    public static final int LEFT = 1 << 2;
    public static final int RIGHT = 1 << 3;
    public static final int JUMP = 1 << 4;
    public static final int SHIFT = 1 << 5;
    public static final int MOVEMENT_KEYS = FORWARD | BACKWARD | LEFT | RIGHT | JUMP;

    long receivedNanos;
    boolean exact;
    int ackedServerTick = -1;
    long ackedPingNanos;

    int movePackets;
    boolean hasPosition;
    boolean hasRotation;
    boolean groundClaimed;
    double x;
    double y;
    double z;
    float yaw;
    float pitch;
    boolean onGround;
    boolean horizontalCollision;

    boolean teleported;
    double teleportX;
    double teleportY;
    double teleportZ;
    float teleportYaw;
    float teleportPitch;
    double teleportSpeed;

    boolean worldChangePending;
    boolean respawned;
    boolean blockChangePending;
    boolean containerOpen;

    int input;
    boolean inputKnown;

    private List<ClientAction> actions = Collections.emptyList();
    private List<Impulse> impulses = Collections.emptyList();
    private int attacks;

    void add(ClientAction action) {
        if (actions.isEmpty()) {
            actions = new ArrayList<>(4);
        }
        actions.add(action);
        if (action instanceof ClientAction.Attack) {
            attacks++;
        }
    }

    void add(Impulse impulse) {
        if (impulses.isEmpty()) {
            impulses = new ArrayList<>(2);
        }
        impulses.add(impulse);
    }

    /** Arrival time of the packet that closed this tick. */
    public long receivedNanos() {
        return receivedNanos;
    }

    /** True when the client marks its own tick ends, which makes per-tick packet rules reliable. */
    public boolean exact() {
        return exact;
    }

    /** Latest server tick whose packets the client had fully processed, or -1 when unknown. */
    public int ackedServerTick() {
        return ackedServerTick;
    }

    /** When the most recently answered ping was sent, or 0 when none was answered yet. */
    public long ackedPingNanos() {
        return ackedPingNanos;
    }

    /** Movement packets in this tick, not counting teleport confirmations. */
    public int movePackets() {
        return movePackets;
    }

    public boolean hasPosition() {
        return hasPosition;
    }

    public boolean hasRotation() {
        return hasRotation;
    }

    /** True when any movement packet of this tick claimed to be standing on something. */
    public boolean groundClaimed() {
        return groundClaimed;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public boolean onGround() {
        return onGround;
    }

    public boolean horizontalCollision() {
        return horizontalCollision;
    }

    /** True when the client confirmed a server teleport just before this tick. */
    public boolean teleported() {
        return teleported;
    }

    public double teleportX() {
        return teleportX;
    }

    public double teleportY() {
        return teleportY;
    }

    public double teleportZ() {
        return teleportZ;
    }

    public float teleportYaw() {
        return teleportYaw;
    }

    public float teleportPitch() {
        return teleportPitch;
    }

    /** Speed the confirmed teleport may have given the player, in blocks per tick. */
    public double teleportSpeed() {
        return teleportSpeed;
    }

    /** True while the client may still be in the world it is being moved out of. */
    public boolean worldChangePending() {
        return worldChangePending;
    }

    /** True for the first tick after the client finished a respawn or world change. */
    public boolean respawned() {
        return respawned;
    }

    /** True while a nearby block change was sent that the client may not have seen yet. */
    public boolean blockChangePending() {
        return blockChangePending;
    }

    /** True when the client is known to be looking at a container screen the server opened. */
    public boolean containerOpen() {
        return containerOpen;
    }

    public boolean inputKnown() {
        return inputKnown;
    }

    public int input() {
        return input;
    }

    public boolean pressed(int key) {
        return (input & key) != 0;
    }

    public List<ClientAction> actions() {
        return actions;
    }

    /** Server-sent velocity that may have started acting on the client in this tick. */
    public List<Impulse> impulses() {
        return impulses;
    }

    public int attacks() {
        return attacks;
    }

    boolean isEmpty() {
        return movePackets == 0 && !teleported && actions.isEmpty();
    }
}
