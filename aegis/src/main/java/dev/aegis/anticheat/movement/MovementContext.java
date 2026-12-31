package dev.aegis.anticheat.movement;

/** Situations that change how a player may legitimately move. */
public enum MovementContext {
    TELEPORT("teleport"),
    RESPAWN("respawn/world change"),
    FLIGHT("flight allowed"),
    GLIDING("elytra"),
    RIPTIDE("riptide"),
    VEHICLE("vehicle"),
    LEVITATION("levitation"),
    FLUID("water/lava"),
    CLIMBING("climbable"),
    STICKY("cobweb/powder snow/berries"),
    HONEY("honey"),
    BOUNCY("slime/bed"),
    PISTON("piston"),
    /** Its lid moves on its own clock, on the client as well as on the server. */
    SHULKER_BOX("shulker box"),
    FISHING_ROD("fishing rod pull"),
    KNOCKBACK("knockback"),
    EXPLOSION("explosion"),
    SNEAKING("sneaking"),
    ATTACK("attack"),
    PLACE("block interaction"),
    BLOCK_CHANGE("nearby block change"),
    COLLISION("wall contact");

    private final String label;

    MovementContext(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
