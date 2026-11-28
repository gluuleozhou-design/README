package harness;

import java.util.IdentityHashMap;

/**
 * The client's clock in the preview: real time normally; in video mode a virtual clock the
 * {@link Video} driver steps exactly one frame at a time (so animations run at true speed no matter
 * how long a frame takes to rasterize). The copy of Wraith's sources the harness compiles has every
 * System.nanoTime()/currentTimeMillis() pointed here, and UiSounds' playback logged here.
 */
public final class Clock {
    private Clock() {}

    public static volatile boolean virtual;
    public static volatile long vnanos;
    private static final IdentityHashMap<Object, String> EVENTS = new IdentityHashMap<>();
    public static java.io.PrintStream soundLog;

    public static long nano() { return virtual ? vnanos : System.nanoTime(); }

    public static long millis() { return virtual ? 1_763_000_000_000L + vnanos / 1_000_000L : System.currentTimeMillis(); }

    public static net.minecraft.sound.SoundEvent event(String id) {
        try {
            Object e = Main.unsafe().allocateInstance(net.minecraft.sound.SoundEvent.class);
            EVENTS.put(e, id);
            return (net.minecraft.sound.SoundEvent) e;
        } catch (Exception ex) {
            return null;
        }
    }

    /** A UI sound played: logged with the (virtual) time for the video's soundtrack. */
    public static void sound(Object ev, float pitch, float vol) {
        String id = EVENTS.getOrDefault(ev, "?");
        if (soundLog != null) soundLog.printf(java.util.Locale.ROOT, "%.4f %s %.3f %.3f%n", vnanos / 1e9, id, pitch, vol);
    }
}
