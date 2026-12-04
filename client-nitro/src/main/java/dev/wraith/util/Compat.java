package dev.wraith.util;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Which launcher Wraith runs in, and whether its hooks into the game actually run there.
 * <p>
 * Lunar Client loads Fabric mods through its own add-on, alongside its own built-in mods and
 * Sodium, and some of Minecraft's code is already changed by the time Wraith's hooks go in. Lunar
 * also uses Right Shift for its own mod menu. So Wraith never relies on one route only: every
 * rendered frame also runs from the HUD if the frame hook is missing, and keybinds are also read
 * straight from the keyboard if the key hook never sees them. Each hook counts how often it runs;
 * {@link #report} writes that to {@code wraith/compat.txt} so a problem on someone's launcher can
 * be seen at a glance.
 */
public final class Compat {
    private Compat() {}

    private static Boolean lunar;

    /** Hook counters (how many times each ran). */
    public static long frameHook, keyHook, mouseHook, moveHook, worldRender, hudRender, framesFromHud, framesFromWorld, keysFromPolling;

    /**
     * Whether the render-pipeline hooks are in (always with mixins; in the Reflect edition only with
     * its agent). Freelook and the ESP Outline style need them; without them they stand down.
     */
    public static volatile boolean renderPipeline = true;

    /** Whether this is Lunar Client. */
    public static boolean lunar() {
        if (lunar != null) return lunar;
        boolean l = false;
        try {
            String cp = (System.getProperty("java.class.path", "") + " " + System.getProperty("user.dir", "")).toLowerCase(Locale.ROOT);
            String dir = FabricLoader.getInstance().getGameDir().toString().toLowerCase(Locale.ROOT);
            l = cp.contains("lunarclient") || cp.contains("lunar-client") || dir.contains("lunarclient") || dir.contains(".lunar");
        } catch (Throwable ignored) {
        }
        for (String c : new String[]{"com.moonsworth.lunar.genesis.Genesis", "com.moonsworth.lunar.client.LunarClient"}) {
            if (l) break;
            try {
                Class.forName(c, false, Compat.class.getClassLoader());
                l = true;
            } catch (Throwable ignored) {
            }
        }
        lunar = l;
        return l;
    }

    /** "Lunar Client", "Fabric"... for messages. */
    public static String launcher() { return lunar() ? "Lunar Client" : "Fabric"; }

    /** Writes which hooks have run to wraith/compat.txt. */
    public static void report() {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("Wraith compatibility report\n");
            sb.append("launcher: ").append(launcher()).append('\n');
            sb.append("sodium: ").append(FabricLoader.getInstance().isModLoaded("sodium")).append('\n');
            sb.append("iris: ").append(FabricLoader.getInstance().isModLoaded("iris")).append('\n');
            sb.append("frame hook: ").append(frameHook).append(" (frames run from the world render instead: ").append(framesFromWorld)
                    .append(", from the HUD: ").append(framesFromHud).append(")\n");
            sb.append("render pipeline hooks: ").append(renderPipeline ? "in" : "off (no agent)").append('\n');
            sb.append("key hook: ").append(keyHook).append(" (keybinds read from the keyboard instead: ").append(keysFromPolling).append(")\n");
            sb.append("mouse hook: ").append(mouseHook).append('\n');
            sb.append("movement packet hook: ").append(moveHook).append('\n');
            sb.append("world render event: ").append(worldRender).append('\n');
            sb.append("hud render event: ").append(hudRender).append('\n');
            var problems = Health.problems();
            sb.append("problems: ").append(problems.isEmpty() ? "none" : problems.size()).append('\n');
            problems.forEach((feature, why) -> sb.append("  ").append(feature).append(": ").append(why).append('\n'));
            Path f = FabricLoader.getInstance().getGameDir().resolve("wraith").resolve("compat.txt");
            Files.createDirectories(f.getParent());
            Files.writeString(f, sb.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.warn("Couldn't write compat.txt: " + e.getMessage());
        }
    }
}
