package dev.wraith.injector.bridge;

import dev.wraith.injector.core.Platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Tiny persisted settings for the launcher backend: last client jar, theme, remembered options.
 *
 * <p>Backed by a plain {@code launcher.properties} in the injector's data directory. Every access is
 * best-effort — a missing or unreadable file just means defaults, so the backend never fails over a
 * preferences problem.</p>
 */
public final class Prefs {

    private final Path file = Platform.dataDir().resolve("launcher.properties");
    private final Properties props = new Properties();

    public Prefs() {
        try {
            if (Files.isRegularFile(file)) {
                try (var in = Files.newInputStream(file)) {
                    props.load(in);
                }
            }
        } catch (Exception ignored) {
            // defaults are fine
        }
    }

    public String get(String key, String fallback) {
        String v = props.getProperty(key);
        return v == null || v.isBlank() ? fallback : v;
    }

    public boolean getBool(String key, boolean fallback) {
        String v = props.getProperty(key);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }

    public void put(String key, String value) {
        if (value == null) {
            props.remove(key);
        } else {
            props.setProperty(key, value);
        }
        save();
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            try (var out = Files.newOutputStream(file)) {
                props.store(out, "Wraith Launcher preferences");
            }
        } catch (Exception ignored) {
            // best effort
        }
    }
}
