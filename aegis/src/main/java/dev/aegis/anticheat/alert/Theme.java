package dev.aegis.anticheat.alert;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** AEGIS's look: deep emerald, dark charcoal, white, and a light green for highlights. */
public final class Theme {

    public static final TextColor EMERALD = TextColor.color(0x0F9D63);
    public static final TextColor HIGHLIGHT = TextColor.color(0x6EE7B7);
    public static final TextColor CHARCOAL = TextColor.color(0x59636B);
    public static final TextColor WHITE = NamedTextColor.WHITE;
    public static final TextColor MUTED = TextColor.color(0xA9B4BC);
    /** For labels of secondary lines: calmer than MUTED, still readable on the dark chat background. */
    public static final TextColor DIM = TextColor.color(0x7D8A93);
    public static final TextColor WARNING = TextColor.color(0xF2B84B);
    public static final TextColor DANGER = TextColor.color(0xE5604D);

    private static final Component PREFIX = Component.text()
        .append(Component.text("[", CHARCOAL))
        .append(Component.text("AEGIS", EMERALD, TextDecoration.BOLD))
        .append(Component.text("] ", CHARCOAL))
        .build();

    private Theme() {
    }

    public static Component prefix() {
        return PREFIX;
    }

    /** A line starting with the AEGIS tag. */
    public static Component tagged(Component message) {
        return PREFIX.append(message);
    }

    public static TextComponent text(String text) {
        return Component.text(text, WHITE);
    }

    public static TextComponent muted(String text) {
        return Component.text(text, MUTED);
    }

    public static TextComponent accent(String text) {
        return Component.text(text, HIGHLIGHT);
    }

    public static Component separator() {
        return Component.text(" | ", CHARCOAL);
    }

    /** A "Label: value" pair. */
    public static Component field(String label, String value, TextColor valueColor) {
        return Component.text(label + ": ", MUTED).append(Component.text(value, valueColor));
    }

    public static Component field(String label, String value) {
        return field(label, value, WHITE);
    }

    public static Component heading(String title) {
        return tagged(Component.text(title, WHITE, TextDecoration.BOLD));
    }
}
