package dev.wraith.hook;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.font.BakedGlyph;
import net.minecraft.client.font.FontStorage;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.network.ClientConnection;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Identifier;

import java.lang.invoke.MethodHandle;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Everything the edition used to read or write through an {@code @Accessor} / {@code @Invoker}
 * mixin, done with cached {@link MethodHandle}s instead. Each handle is built once, on first use,
 * through {@link Mapped} (so names resolve for whichever runtime mappings are active) and kept in a
 * small cache. The method names here match the shapes of the old accessor calls, so the call sites
 * read almost the same.
 */
public final class Accessors {
    private Accessors() {}

    private static final ConcurrentHashMap<String, MethodHandle> CACHE = new ConcurrentHashMap<>();

    private static MethodHandle getter(String key, Class<?> owner, String[] n) {
        return CACHE.computeIfAbsent(key + "#g", k -> Mapped.getter(owner, n[0], n[1], n[2], n[3]));
    }

    private static MethodHandle setter(String key, Class<?> owner, String[] n) {
        return CACHE.computeIfAbsent(key + "#s", k -> Mapped.setter(owner, n[0], n[1], n[2], n[3]));
    }

    private static MethodHandle method(String key, Class<?> owner, String[] n, Class<?>... params) {
        return CACHE.computeIfAbsent(key + "#m", k -> Mapped.method(owner, n[0], n[1], n[2], n[3], params));
    }

    private static Object call(MethodHandle h, Object... args) {
        try {
            return h.invokeWithArguments(args);
        } catch (Throwable t) {
            throw new IllegalStateException("Wraith reflective access failed", t);
        }
    }

    // --- KeyBinding.timesPressed (Input: how many presses are queued, and nudging the count) ---
    public static int keyTimesPressed(KeyBinding kb) {
        return (Integer) call(getter("kbTimes", KeyBinding.class, Names.KB_TIMES_PRESSED), kb);
    }

    public static void setKeyTimesPressed(KeyBinding kb, int n) {
        call(setter("kbTimes", KeyBinding.class, Names.KB_TIMES_PRESSED), kb, n);
    }

    // --- MinecraftClient.attackCooldown (Input: is the attack key off cooldown) ---
    public static int attackCooldown(MinecraftClient mc) {
        return (Integer) call(getter("mcAtk", MinecraftClient.class, Names.MC_ATTACK_COOLDOWN), mc);
    }

    // --- Mouse.x / Mouse.y (place the OS cursor over a slot for an inventory click) ---
    public static void setMouseX(Mouse mouse, double x) {
        call(setter("mouseX", Mouse.class, Names.MOUSE_X), mouse, x);
    }

    public static void setMouseY(Mouse mouse, double y) {
        call(setter("mouseY", Mouse.class, Names.MOUSE_Y), mouse, y);
    }

    // --- HandledScreen.focusedSlot / x / y ---
    public static Slot focusedSlot(HandledScreen<?> screen) {
        return (Slot) call(getter("hsSlot", HandledScreen.class, Names.HS_FOCUSED_SLOT), screen);
    }

    public static int screenX(HandledScreen<?> screen) {
        return (Integer) call(getter("hsX", HandledScreen.class, Names.HS_X), screen);
    }

    public static int screenY(HandledScreen<?> screen) {
        return (Integer) call(getter("hsY", HandledScreen.class, Names.HS_Y), screen);
    }

    // --- GameOptions.serverViewDistance ---
    public static int serverViewDistance(GameOptions options) {
        return (Integer) call(getter("goSvd", GameOptions.class, Names.GO_SERVER_VIEW_DISTANCE), options);
    }

    // --- SimpleOption.value (set Fullbright's gamma past the slider's range) ---
    public static void setOptionValue(SimpleOption<?> option, Object value) {
        call(setter("soVal", SimpleOption.class, Names.SO_VALUE), option, value);
    }

    // --- BakedGlyph.minY / maxY (FontManager measures the font's glyph box) ---
    public static float glyphMinY(BakedGlyph glyph) {
        return (Float) call(getter("bgMinY", BakedGlyph.class, Names.BG_MIN_Y), glyph);
    }

    public static float glyphMaxY(BakedGlyph glyph) {
        return (Float) call(getter("bgMaxY", BakedGlyph.class, Names.BG_MAX_Y), glyph);
    }

    // --- TextRenderer.getFontStorage / FontStorage.getBaked / FontStorage.getId ---
    public static FontStorage fontStorage(TextRenderer tr, Identifier id) {
        return (FontStorage) call(method("trFs", TextRenderer.class, Names.TR_GET_FONT_STORAGE, Identifier.class), tr, id);
    }

    public static BakedGlyph bakedGlyph(FontStorage storage, int codePoint) {
        return (BakedGlyph) call(method("fsBaked", FontStorage.class, Names.FS_GET_BAKED, int.class), storage, codePoint);
    }

    public static Identifier fontStorageId(FontStorage storage) {
        return (Identifier) call(method("fsId", FontStorage.class, Names.FS_GET_ID), storage);
    }

    // --- ClientConnection.channel (the Netty channel the packet hook joins) ---
    public static io.netty.channel.Channel channel(ClientConnection connection) {
        return (io.netty.channel.Channel) call(getter("ccChan", ClientConnection.class, Names.CC_CHANNEL), connection);
    }
}
