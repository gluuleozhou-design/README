package dev.aegis.anticheat.check;

import java.util.Locale;

/** Number formatting for alert texts, independent of the server's locale. */
public final class Text {

    private Text() {
    }

    public static String format(String pattern, Object... values) {
        return String.format(Locale.ROOT, pattern, values);
    }

    /** Blocks per tick as the blocks per second players think in. */
    public static double perSecond(double blocksPerTick) {
        return blocksPerTick * 20.0;
    }
}
