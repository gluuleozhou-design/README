package dev.wraith.model;

import dev.wraith.util.Log;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The active model. Stored in {@code .minecraft/wraith/model.json} (outside the configs, so the
 * Wraith Launcher can set it before the game starts, and every config shares it). Read at start
 * and whenever the menu opens; written when you pick one.
 */
public final class Models {
    private static Model current = Model.NEXUS;
    /** When the model last changed (ms), so the logo and menu can play the change. */
    private static long changedAt;
    private static long fileStamp = -1L;

    private Models() {}

    public static Model current() { return current; }

    public static long changedAt() { return changedAt; }

    private static Path file() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("wraith").resolve("model.json");
        } catch (Throwable t) {
            return null;
        }
    }

    /** Picks a model (saved straight away). */
    public static void set(Model m) {
        if (m == null || m == current) return;
        current = m;
        changedAt = System.currentTimeMillis();
        save();
        Log.info("Model: {}", m.title);
    }

    /** Re-reads the file if it changed since (the launcher may have set a model). */
    public static void refresh() {
        Path f = file();
        if (f == null || !Files.isRegularFile(f)) return;
        try {
            long stamp = Files.getLastModifiedTime(f).toMillis();
            if (stamp == fileStamp) return;
            fileStamp = stamp;
            String s = Files.readString(f, StandardCharsets.UTF_8);
            java.util.regex.Matcher mt = java.util.regex.Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"").matcher(s);
            if (mt.find()) {
                Model m = Model.byName(mt.group(1));
                if (m != current) {
                    current = m;
                    changedAt = System.currentTimeMillis();
                    Log.info("Model from model.json: {}", m.title);
                }
            }
        } catch (Exception e) {
            Log.warn("Could not read model.json ({})", e.toString());
        }
    }

    private static void save() {
        Path f = file();
        if (f == null) return;
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("model.json.tmp");
            Files.writeString(tmp, "{\n  \"model\": \"" + current.title + "\"\n}\n", StandardCharsets.UTF_8);
            Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            fileStamp = Files.getLastModifiedTime(f).toMillis();
        } catch (Exception e) {
            try {
                Files.writeString(f, "{\n  \"model\": \"" + current.title + "\"\n}\n", StandardCharsets.UTF_8);
            } catch (Exception e2) {
                Log.warn("Could not save model.json ({})", e2.toString());
            }
        }
    }
}
