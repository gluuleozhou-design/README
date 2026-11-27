package dev.wraith.model;

/**
 * Wraith's four models: one personality the combat modules take on, all reading the same fight
 * ({@link Mind}) and each playing it its own way ({@link Doctrine}). Nexus is the modules as you
 * set them. A model never lifts a limit from {@code vanilla-possible-rules}: those caps (click
 * rate, flick pace, reactions) are enforced downstream for every model alike, so Oblivion is as
 * fast as the rules allow, never faster.
 */
public enum Model {
    NEXUS("Nexus", "Balanced", "Every module exactly as you set it. Calm, even, adaptable.", Doctrine.nexus()),
    SENTINEL("Sentinel", "Defensive", "Holds its ground. Fights from range and cover, waits for clean openings, heals and re-totems before it's in trouble.", Doctrine.sentinel()),
    REVENANT("Revenant", "Aggressive", "Hunts pops. Leans into every crystal exchange and chains the next pop inside their re-totem gap.", Doctrine.revenant()),
    OBLIVION("Oblivion", "Annihilation", "Only wants the kill. Always on them, fastest legal aim and reactions, chases everywhere, trades for the kill.", Doctrine.oblivion());

    public final String title, role, blurb;
    private final Doctrine doctrine;

    Model(String title, String role, String blurb, Doctrine doctrine) {
        this.title = title;
        this.role = role;
        this.blurb = blurb;
        this.doctrine = doctrine;
    }

    /** How this model fights. */
    public Doctrine doctrine() { return doctrine; }

    /** For the picker: aggression, defence, speed (0..1). */
    public float[] stats() {
        return switch (this) {
            case NEXUS -> new float[]{0.55f, 0.6f, 0.6f};
            case SENTINEL -> new float[]{0.25f, 1f, 0.5f};
            case REVENANT -> new float[]{0.82f, 0.42f, 0.82f};
            case OBLIVION -> new float[]{1f, 0.22f, 1f};
        };
    }

    /** What changes, in a few words each (the picker lists them). */
    public String[] traits() {
        return switch (this) {
            case NEXUS -> new String[]{"Your settings, untouched", "Adapts to the fight", "The original mark"};
            case SENTINEL -> new String[]{"Fights from range and cover, holes up early", "Waits for openings, never trades down", "Heals and re-totems before it's in trouble"};
            case REVENANT -> new String[]{"Learns their re-totem speed, chains pops into it", "Air place double pops and spikes first", "Leans into every crystal trade"};
            case OBLIVION -> new String[]{"Always on them: hop-strafes, chases, pearls in", "Fastest legal aim, crits and reactions", "Trades a totem for the kill"};
        };
    }

    public static Model byName(String s) {
        if (s != null) for (Model m : values()) if (m.title.equalsIgnoreCase(s.trim()) || m.name().equalsIgnoreCase(s.trim())) return m;
        return NEXUS;
    }
}
