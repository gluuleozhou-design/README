package dev.wraith.gui;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/**
 * Wraith's own interface sounds (synthesized for it: {@code assets/wraith/sounds/ui}), all routed
 * through the Interface sounds setting and its volume. Every sound is short and soft, each play has
 * a hair of pitch spread (and clicks, taps and keys have several takes) so repeats never sound
 * machine-identical, and the frequent ones (hover, slider, typing) are rate-limited so sweeping the
 * mouse over a list or dragging a slider never turns into a buzz.
 * <ul>
 *   <li>{@link #hover}: a tiny glassy tick when the pointer moves onto something clickable.</li>
 *   <li>{@link #click}: buttons, chips, picks.</li>
 *   <li>{@link #module}: a module switching on (bright click + high chime) or off (lower, softer).</li>
 *   <li>{@link #toggle}: a setting switch.</li>
 *   <li>{@link #page}: moving to another page in the menu.</li>
 *   <li>{@link #slide}: a slider step, pitched by where the knob is.</li>
 *   <li>{@link #open} / {@link #close}: the menu opening and closing.</li>
 *   <li>{@link #type} / {@link #bind}: typing in a text box, setting a keybind.</li>
 *   <li>{@link #notify}: a toast appearing (info, success, warning, error).</li>
 * </ul>
 */
public final class UiSounds {
    private UiSounds() {}

    private static long lastHover, lastSlide, lastType, quietUntil;
    private static final long[] lastNotify = new long[4];

    /** Wraith's own sounds (assets/wraith/sounds): synthesized for the menu, not vanilla's. */
    private static SoundEvent ev(String id) { return SoundEvent.of(Identifier.of("wraith", id)); }

    private static final SoundEvent HOVER = ev("ui.hover"), CLICK = ev("ui.click"), TOGGLE_ON = ev("ui.toggle_on"),
            TOGGLE_OFF = ev("ui.toggle_off"), MODULE_ON = ev("ui.module_on"), MODULE_OFF = ev("ui.module_off"),
            PAGE = ev("ui.page"), SLIDE = ev("ui.slide"), OPEN = ev("ui.open"), CLOSE = ev("ui.close"),
            TYPE = ev("ui.type"), BIND = ev("ui.bind"), INFO = ev("ui.notify_info"), SUCCESS = ev("ui.notify_success"),
            WARN = ev("ui.notify_warn"), ERROR = ev("ui.notify_error");
    private static final SoundEvent[] MODEL = {ev("ui.model_nexus"), ev("ui.model_sentinel"), ev("ui.model_revenant"), ev("ui.model_oblivion")};
    private static final SoundEvent[] RISE = {ev("ui.rise_nexus"), ev("ui.rise_sentinel"), ev("ui.rise_revenant"), ev("ui.rise_oblivion")};
    private static final SoundEvent[] BLAST = {ev("ui.blast_nexus"), ev("ui.blast_sentinel"), ev("ui.blast_revenant"), ev("ui.blast_oblivion")};
    private static final SoundEvent ZAP = ev("ui.zap");
    private static final SoundEvent NITRO = ev("ui.nitro_ignite");

    private static float volume() {
        ClientSettings s = WraithClient.settingsOrNull();
        if (s == null) return 0.5f;
        return s.uiSounds.get() ? s.soundVolume.getFloat() : 0f;
    }

    /** Plays {@code ev} at {@code pitch} (a touch of random spread, like a real button) and {@code vol} times the setting. */
    private static void play(SoundEvent ev, float pitch, float vol) {
        float v = volume();
        if (v <= 0f || ev == null) return;
        float p = pitch * (0.985f + (float) Math.random() * 0.03f);
        try {
            MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(ev, p, vol * v));
        } catch (RuntimeException ignored) {
        }
    }

    /** Buttons, chips, picks: a deep, weighty click. */
    public static void click() { play(CLICK, 1.0f, 0.55f); }

    /** A setting switch flipped: a click and a glassy blip, up for on and down for off. */
    public static void toggle(boolean on) { play(on ? TOGGLE_ON : TOGGLE_OFF, 1.0f, 0.55f); }

    /** A module switched on or off (from the menu or its key): a click and a two-note chime. */
    public static void module(boolean on) { play(on ? MODULE_ON : MODULE_OFF, 1.0f, 0.6f); }

    /** The pointer moved onto something clickable: a soft low tap (at most one every 55 ms). */
    public static void hover() {
        long now = System.currentTimeMillis();
        if (now < quietUntil || now - lastHover < 55) return;
        lastHover = now;
        play(HOVER, 1.0f, 0.4f);
    }

    /** Another page of the menu: a soft swish. */
    public static void page() { play(PAGE, 1.0f, 0.45f); }

    /** A slider moved a step; {@code fraction} (0-1) is where the knob is, so the detent's pitch follows it. */
    public static void slide(float fraction) {
        long now = System.currentTimeMillis();
        if (now - lastSlide < 40) return;
        lastSlide = now;
        float f = Math.max(0f, Math.min(1f, fraction));
        play(SLIDE, 0.8f + f * 0.6f, 0.35f);
    }

    /** A key typed in a text box (at most one every 25 ms). */
    public static void type() {
        long now = System.currentTimeMillis();
        if (now - lastType < 25) return;
        lastType = now;
        play(TYPE, 1.0f, 0.35f);
    }

    /** A keybind set: a click with a little rising ping. */
    public static void bind() { play(BIND, 1.0f, 0.5f); }

    /** A model was picked: its own sound (a bloom, a shield, a blade, a detonation). */
    public static void model(dev.wraith.model.Model m) {
        quietUntil = System.currentTimeMillis() + 450;
        play(MODEL[m.ordinal()], 1.0f, 0.7f);
    }

    /** The model intro's charge as the flower blooms and collapses (the menu holds its hover ticks off). */
    public static void introRise(dev.wraith.model.Model m) {
        quietUntil = System.currentTimeMillis() + 1100;
        play(RISE[m.ordinal()], 1.0f, 0.55f);
    }

    /** The model intro's explosion, played as it goes off. */
    public static void blast(dev.wraith.model.Model m) {
        play(BLAST[m.ordinal()], 1.0f, 0.7f);
    }

    /** One of Oblivion's quick flashes of lightning on the menu: a soft electric buzz. */
    public static void zap() {
        play(ZAP, 0.94f + (float) Math.random() * 0.12f, 0.16f);
    }

    /** The menu opening: an airy sweep up (hover ticks hold off while it unfolds under the pointer). */
    public static void open() {
        quietUntil = System.currentTimeMillis() + 450;
        play(OPEN, 1.0f, 0.45f);
    }

    public static void close() { play(CLOSE, 1.0f, 0.4f); }

    /** Wraith Nitro: the tag lighting up, a riser into a power chord and a shimmer sweeping left to right. */
    public static void nitro() { play(NITRO, 1.0f, 0.7f); }

    /** A toast appeared: 0 info, 1 success, 2 warning, 3 error (each at most every 250 ms). */
    public static void notify(int kind) {
        if (kind < 0 || kind > 3) return;
        long now = System.currentTimeMillis();
        if (now - lastNotify[kind] < 250) return;
        lastNotify[kind] = now;
        play(switch (kind) {
            case 1 -> SUCCESS;
            case 2 -> WARN;
            case 3 -> ERROR;
            default -> INFO;
        }, 1.0f, 0.4f);
    }

    /** Hover-enter for one element: the tick plays when the pointer arrives, not every frame it stays. */
    public static final class Hover {
        private boolean was;

        public void update(boolean now) {
            if (now && !was) hover();
            was = now;
        }
    }

    /** Hover-enter for a row of items (tabs, options): the tick plays when the pointer reaches a new one. */
    public static final class HoverIndex {
        private int last = -1;

        public void update(int index) {
            if (index >= 0 && index != last) hover();
            last = index;
        }
    }
}
