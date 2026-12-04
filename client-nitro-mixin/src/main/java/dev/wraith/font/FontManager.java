package dev.wraith.font;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import dev.wraith.mixin.BakedGlyphAccessor;
import dev.wraith.mixin.FontStorageInvoker;
import dev.wraith.mixin.TextRendererInvoker;
import dev.wraith.util.Log;
import dev.wraith.util.MathUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.BakedGlyph;
import net.minecraft.client.font.FontStorage;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * Resolves Wraith font styles to Minecraft font ids, measures them and caches the Text objects.
 * <p>
 * Glyphs are baked at the exact physical pixel density they're drawn at (1x-6x), so text stays
 * crisp at every GUI scale. Vertical metrics are measured from the baked glyphs at runtime,
 * which keeps alignment correct without hard-coded offsets. If anything about the custom fonts
 * fails, Wraith falls back to the vanilla font instead of crashing.
 */
public final class FontManager {
    public static final int LEVELS = 6;
    private static final int CACHE_LIMIT = 2048;
    private static final FontStyle[] STYLES = FontStyle.values();

    private static final Identifier[][] IDS = new Identifier[STYLES.length][LEVELS];
    private static final Style[][] TEXT_STYLES = new Style[STYLES.length][LEVELS];
    private static final Metrics[][] METRICS = new Metrics[STYLES.length][LEVELS];
    @SuppressWarnings("unchecked")
    private static final Map<String, Text>[] TEXT_CACHE = (Map<String, Text>[]) new Map<?, ?>[STYLES.length * LEVELS + 1];
    @SuppressWarnings("unchecked")
    private static final Map<String, Float>[] WIDTH_CACHE = (Map<String, Float>[]) new Map<?, ?>[STYLES.length * LEVELS + 1];

    private static int level = 2;
    private static boolean customBroken;

    static {
        for (FontStyle s : STYLES) {
            for (int l = 0; l < LEVELS; l++) {
                IDS[s.ordinal()][l] = Identifier.of("wraith", s.id + "_" + (l + 1));
                TEXT_STYLES[s.ordinal()][l] = Style.EMPTY.withFont(IDS[s.ordinal()][l]);
            }
        }
        for (int i = 0; i < TEXT_CACHE.length; i++) {
            TEXT_CACHE[i] = new HashMap<>();
            WIDTH_CACHE[i] = new HashMap<>();
        }
    }

    private FontManager() {}

    /** Tell the font system how many physical pixels one GUI unit covers right now. */
    public static void setPhysicalScale(float scale) {
        level = MathUtil.clamp(Math.round(scale), 1, LEVELS);
    }

    public static boolean usingCustom() {
        if (customBroken) return false;
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null || s.wraithFonts.get();
    }

    private static int slot(FontStyle st) {
        return usingCustom() ? st.ordinal() * LEVELS + (level - 1) : TEXT_CACHE.length - 1;
    }

    public static Text text(String s, FontStyle st) {
        Map<String, Text> cache = TEXT_CACHE[slot(st)];
        Text t = cache.get(s);
        if (t == null) {
            if (cache.size() > CACHE_LIMIT) cache.clear();
            t = usingCustom() ? Text.literal(s).setStyle(TEXT_STYLES[st.ordinal()][level - 1]) : Text.literal(s);
            cache.put(s, t);
        }
        return t;
    }

    public static float width(String s, FontStyle st) {
        if (s.isEmpty()) return 0f;
        Map<String, Float> cache = WIDTH_CACHE[slot(st)];
        Float w = cache.get(s);
        if (w == null) {
            if (cache.size() > CACHE_LIMIT) cache.clear();
            TextRenderer tr = MinecraftClient.getInstance().textRenderer;
            w = tr.getTextHandler().getWidth(text(s, st)) * fallbackScale(st);
            cache.put(s, w);
        }
        return w;
    }

    /** Scale applied when drawing with the vanilla font fallback. */
    public static float fallbackScale(FontStyle st) {
        return usingCustom() ? 1f : st.size * 0.7f / 7f;
    }

    public static Metrics metrics(FontStyle st) {
        if (!usingCustom()) return Metrics.VANILLA;
        Metrics m = METRICS[st.ordinal()][level - 1];
        if (m != null) return m;
        m = measure(st, level);
        METRICS[st.ordinal()][level - 1] = m;
        return m;
    }

    private static Metrics measure(FontStyle st, int lvl) {
        Identifier id = IDS[st.ordinal()][lvl - 1];
        try {
            TextRenderer tr = MinecraftClient.getInstance().textRenderer;
            FontStorage storage = ((TextRendererInvoker) tr).wraith$getFontStorage(id);
            if (storage == null || !id.equals(((FontStorageInvoker) storage).wraith$getId())) {
                return fail("font '" + id + "' is not loaded");
            }
            BakedGlyph glyph = ((FontStorageInvoker) storage).wraith$getBaked('H');
            BakedGlyphAccessor acc = (BakedGlyphAccessor) (Object) glyph;
            float top = acc.wraith$getMinY();
            float bottom = acc.wraith$getMaxY();
            if (!(bottom - top > 0.5f)) return fail("font '" + id + "' produced empty glyphs");
            return new Metrics(top, bottom);
        } catch (Throwable t) {
            Log.error("Could not measure font " + id + ", falling back to the vanilla font", t);
            dev.wraith.util.Health.problem("Custom font", "couldn't measure " + id + " (" + t + "); the vanilla font is used instead");
            customBroken = true;
            return Metrics.VANILLA;
        }
    }

    private static Metrics fail(String why) {
        if (!customBroken) Log.warn("Custom fonts unavailable ({}), using the vanilla font", why);
        dev.wraith.util.Health.problem("Custom font", why + "; the vanilla font is used instead");
        customBroken = true;
        clearCaches();
        return Metrics.VANILLA;
    }

    /** Called when resources reload: glyph atlases are rebuilt, so re-measure everything. */
    public static void reload() {
        customBroken = false;
        dev.wraith.util.Health.fixed("Custom font"); // measured again on next use
        for (Metrics[] row : METRICS) java.util.Arrays.fill(row, null);
        clearCaches();
    }

    public static void clearCaches() {
        for (int i = 0; i < TEXT_CACHE.length; i++) {
            TEXT_CACHE[i].clear();
            WIDTH_CACHE[i].clear();
        }
    }

    /** Where capital letters start and end relative to the draw origin, in GUI units. */
    public record Metrics(float capTop, float capBottom) {
        static final Metrics VANILLA = new Metrics(0f, 7f);

        public float capHeight() { return capBottom - capTop; }
    }
}
