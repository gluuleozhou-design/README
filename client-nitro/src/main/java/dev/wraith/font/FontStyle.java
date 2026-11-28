package dev.wraith.font;

/**
 * Wraith's type scale. Each style maps to a bundled TTF at a fixed em size (in GUI pixels);
 * the files under assets/wraith/font define one variant per pixel density (1x to 6x).
 */
public enum FontStyle {
    /** Michroma: the wordmark and page titles. */
    DISPLAY("display", 10f),
    /** Poppins SemiBold: section headings. */
    HEADER("header", 10f),
    /** Poppins Medium: names and primary labels. */
    BODY("body", 8f),
    /** Poppins Regular: setting labels. */
    LABEL("label", 8f),
    /** Poppins Regular: descriptions and captions. */
    SMALL("small", 6.75f),
    /** Space Mono: keybinds and live numbers that shouldn't jitter. */
    MONO("mono", 7f),
    /** Great Vibes: the flowing script used for the Wraith wordmark. */
    SCRIPT("script", 23f),
    /** UnifrakturMaguntia: gothic blackletter for the wordmark in the Emerald theme. */
    GOTHIC("gothic", 22f),
    /** Cinzel capitals: Gilded Obsidian's engraved wordmark. */
    DECO("deco", 13f);

    public final String id;
    public final float size;

    /**
     * The wordmark's typeface: gothic blackletter for Emerald, Cinzel for Gilded Obsidian, the script otherwise
     * (Blood Moon keeps the script since v1.9).
     * Decided by the theme you picked, not the live one passed around for drawing: that's a single
     * animated copy that blends the colours and keeps the first theme's name.
     */
    public static FontStyle wordmark(dev.wraith.theme.Theme t) {
        var w = dev.wraith.WraithClient.get();
        String name = w != null && w.themes() != null && w.themes().getTarget() != null ? w.themes().getTarget().name : t == null ? "" : t.name;
        if (name.equals("Gilded Obsidian")) return DECO;
        return name.equals("Emerald") ? GOTHIC : SCRIPT;
    }

    FontStyle(String id, float size) {
        this.id = id;
        this.size = size;
    }
}
