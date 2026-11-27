package dev.wraith.injector;

import dev.wraith.injector.core.ProcessScanner;
import dev.wraith.injector.model.MinecraftInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The command-line classifier is a pure function, so we can pin its behaviour precisely. */
class ProcessAnalysisTest {

    @Test
    void detectsFabricPrismMinecraft() {
        String cmd = "/usr/bin/java -Djava.library.path=natives "
                + "-cp /home/u/.local/share/PrismLauncher/instances/PvP/.minecraft/libraries/... "
                + "net.fabricmc.loader.impl.launch.knot.KnotClient --username Steve "
                + "--version 1.21.4 --gameDir /home/u/.local/share/PrismLauncher/instances/PvP/.minecraft";
        MinecraftInfo mc = ProcessScanner.analyze(cmd);
        assertNotNull(mc, "should detect Minecraft");
        assertEquals("fabric", mc.loader());
        assertEquals("prism", mc.launcher());
        assertEquals("1.21.4", mc.version());
        assertNotNull(mc.gameDir());
        assertNotNull(mc.instanceDir());
        assertEquals("PvP", mc.instanceDir().getFileName().toString());
    }

    @Test
    void detectsVanillaMinecraft() {
        String cmd = "java -cp client.jar net.minecraft.client.main.Main --version 1.20.1 "
                + "--gameDir /home/u/.minecraft";
        MinecraftInfo mc = ProcessScanner.analyze(cmd);
        assertNotNull(mc);
        assertEquals("vanilla", mc.loader());
        assertEquals("1.20.1", mc.version());
    }

    @Test
    void ignoresNonMinecraftJvm() {
        assertNull(ProcessScanner.analyze("java -jar gradle-wrapper.jar build"));
        assertNull(ProcessScanner.analyze("java -cp app.jar org.example.MyServer"));
        assertNull(ProcessScanner.analyze(""));
        assertNull(ProcessScanner.analyze(null));
    }

    @Test
    void readsVersionFromVersionsPath() {
        String cmd = "java -cp /opt/mc/versions/1.21.4/1.21.4.jar net.minecraft.client.main.Main";
        MinecraftInfo mc = ProcessScanner.analyze(cmd);
        assertNotNull(mc);
        assertEquals("1.21.4", mc.version());
    }
}
