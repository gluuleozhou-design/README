package dev.wraith.module;

import dev.wraith.render.Icon;

/** Game-mode sections inside the Combat category. A module can belong to several. */
public enum Section {
    CRYSTAL("Crystal", "Anchors, crystals and totems", Icon.CRYSTAL),
    SWORD("Sword", "Aim, triggers and shield play", Icon.SWORD),
    MACE("Mace", "Smashes, swaps, elytra and wind charges", Icon.MACE),
    UHC("UHC / SMP", "Webs, stuns, gapples and clutches", Icon.HEART),
    POT("Pot", "Healing potions and refills", Icon.POTION),
    NETH_POT("Neth Pot", "Netherite, potions and totems", Icon.HELMET),
    CART("Cart", "Rails, TNT minecarts, flame bows and crossbows", Icon.CART);

    public final String title;
    public final String description;
    public final Icon icon;

    Section(String title, String description, Icon icon) {
        this.title = title;
        this.description = description;
        this.icon = icon;
    }
}
