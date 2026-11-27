package dev.wraith.gui;

import dev.wraith.injector.core.Platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Tiny persisted settings for the launcher: last client jar, window placement, theme accent.
 *
 * <p>Backed by a plain {@code launcher.properties} in the injector's data directory. Every access is
 * best-effort — a missing or unreadable file just means defaults, so the launcher never fails to
 * start over a preferences problem.</p>
 */
final class Prefs {

    private final Path file = Platform.dataDir().resolve("launcher.properties");
    private final Properties props = new Properties();

    Prefs() {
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

    String get(String key, String fallback) {
        String v = props.getProperty(key);
        return v == null || v.isBlank() ? fallback : v;
    }

    double getDouble(String key, double fallback) {
        try {
            return Double.parseDouble(props.getProperty(key));
        } catch (Exception e) {
            return fallback;
        }
    }

    boolean getBool(String key, boolean fallback) {
        String v = props.getProperty(key);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }

    void put(String key, String value) {
        if (value == null) {
            props.remove(key);
        } else {
            props.setProperty(key, value);
        }
        save();
    }

    void put(String key, double value) {
        put(key, Double.toString(value));
    }

    void put(String key, boolean value) {
        put(key, Boolean.toString(value));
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
