package dev.wraith.injector.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Operating-system awareness: where things live on each platform.
 *
 * <p>The injector is cross-platform (like Minecraft itself), so every path that differs by OS is
 * resolved here rather than sprinkled through the code.</p>
 */
public final class Platform {

    public enum Os { WINDOWS, MAC, LINUX, OTHER }

    private static final Os OS = detect();

    private Platform() {
    }

    public static Os os() {
        return OS;
    }

    public static boolean isWindows() {
        return OS == Os.WINDOWS;
    }

    private static Os detect() {
        String n = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (n.contains("win")) {
            return Os.WINDOWS;
        }
        if (n.contains("mac") || n.contains("darwin")) {
            return Os.MAC;
        }
        if (n.contains("nux") || n.contains("nix") || n.contains("aix")) {
            return Os.LINUX;
        }
        return Os.OTHER;
    }

    /** Where the injector keeps its own logs, config and bundled agent. */
    public static Path dataDir() {
        String home = System.getProperty("user.home", ".");
        return switch (OS) {
            case WINDOWS -> {
                String local = System.getenv("LOCALAPPDATA");
                Path base = local != null && !local.isBlank() ? Path.of(local) : Path.of(home, "AppData", "Local");
                yield base.resolve("WraithLoader");
            }
            case MAC -> Path.of(home, "Library", "Application Support", "WraithLoader");
            default -> {
                String xdg = System.getenv("XDG_DATA_HOME");
                Path base = xdg != null && !xdg.isBlank() ? Path.of(xdg) : Path.of(home, ".local", "share");
                yield base.resolve("WraithLoader");
            }
        };
    }

    public static Path logFile() {
        return dataDir().resolve("logs").resolve("wraith-loader.log");
    }

    /** Transient handshake/log files the agent writes back to. */
    public static Path runtimeDir() {
        return dataDir().resolve("runtime");
    }

    /** The vanilla {@code .minecraft} directory for this OS, if it exists. */
    public static Path vanillaMinecraft() {
        String home = System.getProperty("user.home", ".");
        return switch (OS) {
            case WINDOWS -> {
                String appdata = System.getenv("APPDATA");
                Path base = appdata != null && !appdata.isBlank() ? Path.of(appdata) : Path.of(home, "AppData", "Roaming");
                yield base.resolve(".minecraft");
            }
            case MAC -> Path.of(home, "Library", "Application Support", "minecraft");
            default -> Path.of(home, ".minecraft");
        };
    }

    /**
     * Candidate root directories of common launchers (Prism, MultiMC, PolyMC, ...). Only those that
     * exist are returned.
     */
    public static List<Path> launcherRoots() {
        String home = System.getProperty("user.home", ".");
        List<Path> candidates = new ArrayList<>();
        switch (OS) {
            case WINDOWS -> {
                String appdata = System.getenv("APPDATA");
                Path roaming = appdata != null && !appdata.isBlank() ? Path.of(appdata) : Path.of(home, "AppData", "Roaming");
                candidates.add(roaming.resolve("PrismLauncher"));
                candidates.add(roaming.resolve("PolyMC"));
                candidates.add(roaming.resolve(".minecraft").getParent()); // noop-safe
                candidates.add(Path.of(home, "AppData", "Local", "Programs", "MultiMC"));
                candidates.add(Path.of(home, "MultiMC"));
            }
            case MAC -> {
                candidates.add(Path.of(home, "Library", "Application Support", "PrismLauncher"));
                candidates.add(Path.of(home, "Library", "Application Support", "PolyMC"));
                candidates.add(Path.of(home, "Library", "Application Support", "MultiMC"));
            }
            default -> {
                candidates.add(Path.of(home, ".local", "share", "PrismLauncher"));
                candidates.add(Path.of(home, ".local", "share", "PolyMC"));
                candidates.add(Path.of(home, ".local", "share", "multimc"));
                candidates.add(Path.of(home, ".var", "app", "org.prismlauncher.PrismLauncher", "data", "PrismLauncher"));
                candidates.add(Path.of(home, "MultiMC"));
            }
        }
        List<Path> existing = new ArrayList<>();
        for (Path p : candidates) {
            try {
                if (p != null && Files.isDirectory(p)) {
                    existing.add(p);
                }
            } catch (Exception ignored) {
                // skip unreadable candidates
            }
        }
        return existing;
    }
}
