package dev.wraith.module;

import dev.wraith.render.Icon;

public enum Category {
    COMBAT("Combat", "Crystal, sword, mace, UHC and pot PvP", Icon.CROSSHAIR),
    PLAYER("Player", "Eating, tools and your character", Icon.PERSON),
    MOVEMENT("Movement", "How you get around", Icon.BOLT),
    RENDER("Render", "What you see in the world", Icon.EYE),
    CLIENT("Client", "Wraith itself", Icon.LOGO);

    public final String title;
    public final String description;
    public final Icon icon;

    Category(String title, String description, Icon icon) {
        this.title = title;
        this.description = description;
        this.icon = icon;
    }
}
