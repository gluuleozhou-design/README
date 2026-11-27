package dev.wraith.injector;

import dev.wraith.injector.core.Attacher;
import dev.wraith.injector.core.InstanceScanner;
import dev.wraith.injector.core.JarInspector;
import dev.wraith.injector.model.JarInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JarAndMetadataTest {

    @Test
    void inspectsRuntimeInjectableFabricJar(@TempDir Path dir) throws Exception {
        Path jar = dir.resolve("wraith.jar");
        String modJson = """
            { "schemaVersion": 1, "id": "wraith", "name": "Wraith", "version": "1.0.0",
              "environment": "client",
              "entrypoints": { "client": ["dev.wraith.WraithClient"] },
              "mixins": ["wraith.mixins.json"],
              "depends": { "minecraft": "~1.21.4", "fabricloader": ">=0.16.9" } }
            """;
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jar))) {
            put(jos, "fabric.mod.json", modJson.getBytes(StandardCharsets.UTF_8));
            // an empty class entry so runtimeInjectable detection fires
            put(jos, "dev/wraith/agent/InjectedEntry.class", new byte[]{(byte) 0xCA, (byte) 0xFE});
        }

        JarInfo info = JarInspector.inspect(jar);
        assertTrue(info.valid());
        assertTrue(info.hasFabricModJson());
        assertNotNull(info.mod());
        assertEquals("wraith", info.mod().id());
        assertEquals("~1.21.4", info.mod().minecraftRange());
        assertEquals(">=0.16.9", info.mod().loaderRange());
        assertTrue(info.mod().clientEntrypoints().contains("dev.wraith.WraithClient"));
        assertTrue(info.runtimeInjectable(), "InjectedEntry.class present -> runtime-injectable");
        assertNotNull(info.sha256());
        assertEquals(64, info.sha256().length());
    }

    @Test
    void rejectsNonJar(@TempDir Path dir) throws Exception {
        Path notJar = dir.resolve("note.txt");
        Files.writeString(notJar, "not a jar");
        JarInfo info = JarInspector.inspect(notJar);
        assertFalse(info.valid());
        assertNotNull(info.error());
    }

    @Test
    void parsesMmcPack() throws Exception {
        String pack = """
            { "components": [
              { "uid": "net.minecraft", "version": "1.21.4" },
              { "uid": "net.fabricmc.fabric-loader", "version": "0.16.9" }
            ] }
            """;
        // analyzeMmcPack is package-private; reach it reflectively from this test package sibling.
        Method m = InstanceScanner.class.getDeclaredMethod("analyzeMmcPack", String.class);
        m.setAccessible(true);
        String[] vl = (String[]) m.invoke(null, pack);
        assertEquals("1.21.4", vl[0]);
        assertEquals("fabric", vl[1]);
    }

    @Test
    void optionEncodingSurvivesPathsWithSpacesAndDelimiters() {
        Map<String, String> opts = new LinkedHashMap<>();
        opts.put("client", "/home/My Games/wraith;v=1.jar");
        opts.put("mode", "attach");
        String encoded = Attacher.encodeOptions(opts);
        // No raw delimiters inside values that would break the k=v;k=v grammar.
        assertFalse(encoded.replace("client=", "").replace("mode=", "").contains("; "));
        assertTrue(encoded.contains("%3B") || encoded.contains("%3b")); // ';' escaped
        assertTrue(encoded.startsWith("client="));
    }

    private static void put(JarOutputStream jos, String name, byte[] data) throws Exception {
        jos.putNextEntry(new JarEntry(name));
        jos.write(data);
        jos.closeEntry();
    }
}
