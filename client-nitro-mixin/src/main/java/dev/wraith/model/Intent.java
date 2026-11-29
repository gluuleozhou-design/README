package dev.wraith.model;

/**
 * What the active model wants to do right now, read from the fight every tick by {@link Mind}.
 * Ordered from most defensive to most aggressive; every combat module reads the same intent, so
 * the whole client moves as one player.
 */
public enum Intent {
    /** Their next blast or hit could finish you: shelter, re-totem, escape. Overrides everything. */
    SURVIVE("Survive", -0.60f),
    /** Behind on health, totems or the exchange: back off, heal and reset before re-engaging. */
    REGROUP("Regroup", -0.32f),
    /** Even fight: measured, takes only what's clearly worth it. */
    HOLD("Hold", 0f),
    /** Ahead or the model's nature: keeps steady pressure on them. */
    PRESSURE("Pressure", 0.12f),
    /** They're open (eating, standing still re-toteming, shield up, webbed): make them pay. */
    PUNISH("Punish", 0.20f),
    /** A totem just popped: chain the next pop inside their re-totem gap. */
    CHAIN("Chain", 0.28f),
    /** A kill is on the table: everything goes in. */
    ALL_IN("All in", 0.45f);

    public final String title;
    /** How far this intent leans the fight (added on top of the model's base lean, scaled by its gain). */
    public final float lean;

    Intent(String title, float lean) {
        this.title = title;
        this.lean = lean;
    }

    /** More aggressive than {@code o}. */
    public boolean above(Intent o) { return ordinal() > o.ordinal(); }

    /** Backing off (Survive or Regroup). */
    public boolean defensive() { return this == SURVIVE || this == REGROUP; }

    /** Going for it (Chain or All in). */
    public boolean committed() { return this == CHAIN || this == ALL_IN; }
}
