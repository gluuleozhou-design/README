package dev.aegis.anticheat.check;

public enum CheckCategory {
    MOVEMENT("Movement"),
    COMBAT("Combat"),
    INTERACTION("Interaction"),
    PACKET("Packet");

    private final String label;

    CheckCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
