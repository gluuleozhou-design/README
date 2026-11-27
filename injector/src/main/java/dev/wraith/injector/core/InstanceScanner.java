package dev.wraith.injector.core;

import dev.wraith.injector.model.Instance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Finds Minecraft instances to install the client into (pre-launch mode).
 *
 * <p>Covers the launchers people actually run a modded client from — Prism, MultiMC, PolyMC — plus
 * the vanilla {@code .minecraft}. For each instance it reads the real metadata the launcher stores
 * ({@code instance.cfg} for the name, {@code mmc-pack.json} for the Minecraft version and loader),
 * so the picker shows "PvP · 1.21.4 · Fabric" rather than a bare folder.</p>
 */
public final class InstanceScanner {

    private final Diagnostics diag;

    public InstanceScanner(Diagnostics diag) {
        this.diag = diag;
    }

    public List<Instance> scan() {
        List<Instance> out = new ArrayList<>();
        for (Path root : Platform.launcherRoots()) {
            String launcher = launcherName(root);
            Path instancesDir = root.resolve("instances");
            if (Files.isDirectory(instancesDir)) {
                try (Stream<Path> dirs = Files.list(instancesDir)) {
                    dirs.filter(Files::isDirectory).forEach(dir -> {
                        Instance inst = readMmcInstance(dir, launcher);
                        if (inst != null) {
                            out.add(inst);
                        }
                    });
                } catch (IOException e) {
                    diag.warn("Could not list instances in " + instancesDir + ": " + e);
                }
            }
        }
        // Vanilla .minecraft as a fallback target.
        Path vanilla = Platform.vanillaMinecraft();
        if (Files.isDirectory(vanilla)) {
            out.add(vanillaInstance(vanilla));
        }
        diag.info("Found " + out.size() + " installable instance(s)");
        return out;
    }

    private Instance readMmcInstance(Path dir, String launcher) {
        // The game dir is <instance>/.minecraft (modern) or <instance>/minecraft (older MultiMC).
        Path gameDir = dir.resolve(".minecraft");
        if (!Files.isDirectory(gameDir)) {
            Path alt = dir.resolve("minecraft");
            if (Files.isDirectory(alt)) {
                gameDir = alt;
            }
        }
        // Skip folders that clearly aren't instances.
        if (!Files.exists(dir.resolve("instance.cfg")) && !Files.exists(dir.resolve("mmc-pack.json"))
                && !Files.isDirectory(gameDir)) {
            return null;
        }

        String name = readIniValue(dir.resolve("instance.cfg"), "name");
        if (name == null || name.isBlank()) {
            name = dir.getFileName().toString();
        }

        String version = "unknown";
        String loader = "vanilla";
        Path pack = dir.resolve("mmc-pack.json");
        if (Files.isRegularFile(pack)) {
            try {
                String[] vl = analyzeMmcPack(Files.readString(pack, StandardCharsets.UTF_8));
                version = vl[0];
                loader = vl[1];
            } catch (Exception e) {
                diag.warn("Could not read " + pack + ": " + e);
            }
        }
        Path modsDir = gameDir.resolve("mods");
        return new Instance(name, launcher, gameDir, modsDir, loader, version, false);
    }

    private Instance vanillaInstance(Path minecraft) {
        String loader = "vanilla";
        Path versions = minecraft.resolve("versions");
        if (Files.isDirectory(versions)) {
            try (Stream<Path> v = Files.list(versions)) {
                boolean fabric = v.map(p -> p.getFileName().toString().toLowerCase())
                        .anyMatch(n -> n.contains("fabric"));
                if (fabric) {
                    loader = "fabric";
                }
            } catch (IOException ignored) {
                // leave loader as vanilla
            }
        }
        return new Instance("Vanilla (.minecraft)", "vanilla", minecraft,
                minecraft.resolve("mods"), loader, "unknown", false);
    }

    /**
     * Parses an {@code mmc-pack.json} for the Minecraft version and loader. Returns
     * {@code [version, loader]}. Package-visible and pure, for direct testing.
     */
    static String[] analyzeMmcPack(String json) {
        String version = "unknown";
        String loader = "vanilla";
        Object root = MiniJson.parse(json);
        List<Object> components = MiniJson.asArray(MiniJson.path(root, "components"));
        if (components != null) {
            for (Object c : components) {
                Map<String, Object> comp = MiniJson.asObject(c);
                if (comp == null) {
                    continue;
                }
                String uid = MiniJson.str(comp.get("uid"));
                String ver = MiniJson.str(comp.get("version"));
                if (uid == null) {
                    continue;
                }
                switch (uid) {
                    case "net.minecraft" -> version = ver != null ? ver : version;
                    case "net.fabricmc.fabric-loader" -> loader = "fabric";
                    case "org.quiltmc.quilt-loader" -> loader = "quilt";
                    case "net.minecraftforge" -> loader = "forge";
                    case "net.neoforged" -> loader = "neoforge";
                    default -> { /* ignore other components */ }
                }
            }
        }
        return new String[]{version, loader};
    }

    private static String launcherName(Path root) {
        String n = root.getFileName().toString().toLowerCase();
        if (n.contains("prism")) {
            return "prism";
        }
        if (n.contains("polymc")) {
            return "polymc";
        }
        if (n.contains("multimc")) {
            return "multimc";
        }
        return "launcher";
    }

    private static String readIniValue(Path file, String key) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0 && line.substring(0, eq).trim().equalsIgnoreCase(key)) {
                    return line.substring(eq + 1).trim();
                }
            }
        } catch (IOException ignored) {
            // treat as absent
        }
        return null;
    }
}
