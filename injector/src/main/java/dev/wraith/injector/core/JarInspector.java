package dev.wraith.injector.core;

import dev.wraith.injector.model.JarInfo;
import dev.wraith.injector.model.ModInfo;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Validates and fingerprints a client jar before injection.
 *
 * <p>This is the "is this thing even safe to load" gate, upgraded from the baseplate's read-only
 * check into something an injector can rely on:</p>
 * <ul>
 *   <li>confirms the file is a readable ZIP/JAR,</li>
 *   <li>computes a SHA-256 so a specific build can be identified and pinned,</li>
 *   <li>parses {@code fabric.mod.json} for id / name / version / dependency ranges / entrypoints,</li>
 *   <li>detects whether the jar is a runtime-injection build (publishes
 *       {@code dev.wraith.agent.InjectedEntry}),</li>
 *   <li>detects whether the jar is itself a java agent (manifest {@code Premain/Agent-Class}).</li>
 * </ul>
 */
public final class JarInspector {

    private static final String FABRIC_MOD_JSON = "fabric.mod.json";
    private static final String INJECTED_ENTRY = "dev/wraith/agent/InjectedEntry.class";

    private JarInspector() {
    }

    public static JarInfo inspect(Path path) {
        if (path == null) {
            return rejected(null, "No file given");
        }
        if (!Files.isRegularFile(path)) {
            return rejected(path, "Not a file: " + path);
        }
        long size;
        try {
            size = Files.size(path);
        } catch (Exception e) {
            return rejected(path, "Could not read file size: " + e.getMessage());
        }

        String sha = sha256(path);

        try (ZipFile zip = new ZipFile(path.toFile())) {
            boolean hasEntry = zip.getEntry(INJECTED_ENTRY) != null;
            boolean isAgent = readAgentManifest(zip);

            ZipEntry modEntry = zip.getEntry(FABRIC_MOD_JSON);
            ModInfo mod = null;
            if (modEntry != null) {
                mod = parseMod(zip, modEntry);
            }
            return new JarInfo(path, true, size, sha, modEntry != null, mod, hasEntry, isAgent, null);
        } catch (Exception e) {
            return new JarInfo(path, false, size, sha, false, null, false, false,
                    "Not a readable jar/zip: " + e.getMessage());
        }
    }

    private static boolean readAgentManifest(ZipFile zip) {
        try {
            ZipEntry mf = zip.getEntry("META-INF/MANIFEST.MF");
            if (mf == null) {
                return false;
            }
            try (InputStream in = zip.getInputStream(mf)) {
                Manifest manifest = new Manifest(in);
                Attributes a = manifest.getMainAttributes();
                return a.getValue("Premain-Class") != null
                        || a.getValue("Agent-Class") != null
                        || a.getValue("Launcher-Agent-Class") != null;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static ModInfo parseMod(ZipFile zip, ZipEntry entry) {
        try (InputStream in = zip.getInputStream(entry)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Object root = MiniJson.parse(text);
            Map<String, Object> obj = MiniJson.asObject(root);
            if (obj == null) {
                return null;
            }
            String id = MiniJson.str(obj.get("id"));
            String name = MiniJson.str(obj.get("name"));
            String version = MiniJson.str(obj.get("version"));
            String mcRange = MiniJson.str(MiniJson.path(root, "depends", "minecraft"));
            String loaderRange = MiniJson.str(MiniJson.path(root, "depends", "fabricloader"));
            List<String> clientEntry = stringList(MiniJson.path(root, "entrypoints", "client"));
            List<String> mixins = stringList(obj.get("mixins"));
            return new ModInfo(id, name, version, mcRange, loaderRange, clientEntry, mixins);
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> stringList(Object o) {
        List<String> out = new ArrayList<>();
        List<Object> arr = MiniJson.asArray(o);
        if (arr != null) {
            for (Object item : arr) {
                if (item instanceof Map) {
                    // entrypoints can be {"adapter":..,"value":..}
                    Object v = MiniJson.asObject(item).get("value");
                    out.add(v == null ? item.toString() : v.toString());
                } else if (item != null) {
                    out.add(item.toString());
                }
            }
        } else if (o instanceof String s) {
            out.add(s);
        }
        return out;
    }

    private static String sha256(Path path) {
        try (InputStream in = Files.newInputStream(path);
             DigestInputStream din = new DigestInputStream(in, MessageDigest.getInstance("SHA-256"))) {
            byte[] buf = new byte[1 << 16];
            while (din.read(buf) >= 0) {
                // consume to feed the digest
            }
            byte[] digest = din.getMessageDigest().digest();
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static JarInfo rejected(Path path, String error) {
        return new JarInfo(path, false, 0, null, false, null, false, false, error);
    }
}
