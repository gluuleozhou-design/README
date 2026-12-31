package dev.aegis.anticheat.packet;

/**
 * Velocity the server handed to the client.
 *
 * @param epoch    acknowledgement epoch the packet was written in, see {@link PacketMonitor}
 * @param additive true for explosions, which add to current velocity; false for knockback, which replaces it
 */
public record Impulse(int epoch, double x, double y, double z, boolean additive) {

    public double horizontal() {
        return Math.sqrt(x * x + z * z);
    }
}
