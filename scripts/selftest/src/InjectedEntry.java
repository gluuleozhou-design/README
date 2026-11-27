package dev.wraith.agent;

import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * A STAND-IN for the real client's {@code dev.wraith.agent.InjectedEntry}, used only by the
 * self-test. It proves the full injection handshake end to end without needing Minecraft:
 *
 *   injector  ->  Attach API  ->  wraith-agent.jar (agentmain)  ->  classpath graft  ->  THIS class
 *
 * The real version (in ../../../client) does the same handoff but then wires up the Wraith client
 * against live Minecraft types. Here we just record proof that we are running inside the target JVM
 * with a working {@link Instrumentation}, then return a status string the agent reports back.
 */
public final class InjectedEntry {

    public static String inject(Instrumentation inst, Map<String, String> options) throws Exception {
        int loaded = inst.getAllLoadedClasses().length;
        long pid = ProcessHandle.current().pid();
        boolean retransform = inst.isRetransformClassesSupported();

        String markerProp = System.getProperty("wraith.selftest.marker");
        if (markerProp != null) {
            String body = "INJECTED-OK\n"
                    + "pid=" + pid + "\n"
                    + "loadedClasses=" + loaded + "\n"
                    + "retransform=" + retransform + "\n"
                    + "options=" + options + "\n";
            Files.write(Path.of(markerProp), body.getBytes(StandardCharsets.UTF_8));
        }
        return "selftest-client-up pid=" + pid + " classes=" + loaded + " retransform=" + retransform;
    }

    private InjectedEntry() {
    }
}
