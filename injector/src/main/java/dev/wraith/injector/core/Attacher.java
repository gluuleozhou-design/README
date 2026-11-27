package dev.wraith.injector.core;

import com.sun.tools.attach.AgentInitializationException;
import com.sun.tools.attach.AgentLoadException;
import com.sun.tools.attach.VirtualMachine;
import dev.wraith.injector.model.InjectResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/**
 * Performs the actual runtime injection via the Java Attach API.
 *
 * <p>This is the real thing the baseplate refused to do: attach to a live JVM, load the Wraith
 * agent into it ({@link VirtualMachine#loadAgent}), and read back exactly what happened. The agent
 * writes a JSON handshake to a private file; {@code loadAgent} blocks until the agent's
 * {@code agentmain} returns, so by the time it unblocks the handshake is on disk and we parse it
 * into an {@link InjectResult}.</p>
 */
public final class Attacher {

    private final Diagnostics diag;
    private final Path runtimeDir;

    public Attacher(Diagnostics diag) {
        this(diag, Platform.runtimeDir());
    }

    public Attacher(Diagnostics diag, Path runtimeDir) {
        this.diag = diag;
        this.runtimeDir = runtimeDir;
    }

    /**
     * Attaches to {@code pid}, loads {@code agentJar}, and asks it to inject {@code clientJar}.
     *
     * @param pid        the target JVM's attach id
     * @param agentJar   the built {@code wraith-agent.jar}
     * @param clientJar  the Wraith client jar to inject (may be {@code null} to only prepare the JVM)
     * @param extraOpts  extra agent options to forward (merged last)
     */
    public InjectResult inject(String pid, Path agentJar, Path clientJar, Map<String, String> extraOpts) {
        List<String> trace = new ArrayList<>();
        if (agentJar == null || !Files.isRegularFile(agentJar)) {
            return fail(trace, "Agent jar not found: " + agentJar);
        }

        Path handshake = runtimeDir.resolve("handshake-" + UUID.randomUUID() + ".json");
        Path agentLog = runtimeDir.resolve("agent-" + pid + ".log");
        try {
            Files.createDirectories(runtimeDir);
        } catch (Exception e) {
            diag.warn("Could not create runtime dir " + runtimeDir + ": " + e);
        }

        Map<String, String> opts = new LinkedHashMap<>();
        opts.put("mode", "attach");
        if (clientJar != null) {
            opts.put("client", clientJar.toAbsolutePath().toString());
        }
        opts.put("log", agentLog.toString());
        opts.put("handshake", handshake.toString());
        if (extraOpts != null) {
            opts.putAll(extraOpts);
        }
        String argString = encodeOptions(opts);

        diag.info("Attaching to pid " + pid + " …");
        VirtualMachine vm = null;
        try {
            vm = VirtualMachine.attach(pid);
            diag.info("Attached. Loading agent " + agentJar.getFileName() + " …");
            vm.loadAgent(agentJar.toAbsolutePath().toString(), argString);
            diag.info("Agent returned from agentmain; reading handshake …");
        } catch (AgentInitializationException e) {
            // agentmain ran but signalled a non-zero return code; the handshake often still exists.
            diag.warn("Agent initialisation returned code " + e.returnValue() + "; checking handshake");
            trace.add("AgentInitializationException code=" + e.returnValue());
        } catch (AgentLoadException e) {
            return fail(trace, "The JVM refused to load the agent: " + e.getMessage());
        } catch (com.sun.tools.attach.AttachNotSupportedException e) {
            return fail(trace, "Target JVM does not support attach: " + e.getMessage());
        } catch (java.io.IOException e) {
            return fail(trace, "I/O error attaching to pid " + pid + ": " + e.getMessage());
        } catch (Throwable t) {
            return fail(trace, "Unexpected error attaching to pid " + pid + ": " + t);
        } finally {
            if (vm != null) {
                try {
                    vm.detach();
                } catch (Exception ignored) {
                    // detaching best effort
                }
            }
        }

        InjectResult result = readHandshake(handshake, trace);
        if (result != null) {
            diag.info("Injection result: ok=" + result.ok() + " strategy=" + result.classpathStrategy()
                    + " status=" + result.clientStatus());
            return result;
        }
        return fail(trace, "Agent produced no handshake; see agent log at " + agentLog);
    }

    /** Lightweight read of a target's system properties, for the environment panel. No agent load. */
    public Map<String, String> readSystemProperties(String pid) {
        Map<String, String> out = new LinkedHashMap<>();
        VirtualMachine vm = null;
        try {
            vm = VirtualMachine.attach(pid);
            Properties props = vm.getSystemProperties();
            for (String key : new String[]{"java.version", "java.vendor", "os.name", "os.arch",
                    "sun.java.command", "minecraft.version"}) {
                String v = props.getProperty(key);
                if (v != null) {
                    out.put(key, v);
                }
            }
        } catch (Throwable t) {
            diag.warn("Could not read system properties of pid " + pid + ": " + t);
        } finally {
            if (vm != null) {
                try {
                    vm.detach();
                } catch (Exception ignored) {
                    // best effort
                }
            }
        }
        return out;
    }

    private InjectResult readHandshake(Path handshake, List<String> trace) {
        if (!Files.isRegularFile(handshake)) {
            return null;
        }
        try {
            String json = Files.readString(handshake, StandardCharsets.UTF_8);
            Object root = MiniJson.parse(json);
            Map<String, Object> o = MiniJson.asObject(root);
            if (o == null) {
                return null;
            }
            Map<String, String> caps = new LinkedHashMap<>();
            Map<String, Object> capObj = MiniJson.asObject(o.get("capabilities"));
            if (capObj != null) {
                capObj.forEach((k, v) -> caps.put(k, v == null ? "" : v.toString()));
            }
            List<String> transcript = new ArrayList<>(trace);
            List<Object> tr = MiniJson.asArray(o.get("transcript"));
            if (tr != null) {
                for (Object line : tr) {
                    if (line != null) {
                        transcript.add(line.toString());
                    }
                }
            }
            return new InjectResult(
                    bool(o.get("ok")),
                    str(o.get("phase"), "agentmain"),
                    bool(o.get("fabricPresent")),
                    bool(o.get("fabricMixinsPresent")),
                    str(o.get("targetClassLoader"), ""),
                    str(o.get("classpathStrategy"), "none"),
                    (int) num(o.get("loadedClassCount")),
                    str(o.get("clientStatus"), ""),
                    str(o.get("message"), ""),
                    caps,
                    transcript);
        } catch (Exception e) {
            diag.error("Could not parse handshake " + handshake, e);
            return null;
        } finally {
            try {
                Files.deleteIfExists(handshake);
            } catch (Exception ignored) {
                // leave it for diagnostics if we cannot delete
            }
        }
    }

    /** Mirrors {@code dev.wraith.agent.AgentOptions} encoding so paths survive the attach protocol. */
    public static String encodeOptions(Map<String, String> opts) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> e : opts.entrySet()) {
            if (!first) {
                sb.append(';');
            }
            first = false;
            sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        return sb.toString();
    }

    public static String encode(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%' || c == ';' || c == '=' || c < 0x20) {
                sb.append('%').append(String.format("%02X", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private InjectResult fail(List<String> trace, String message) {
        diag.error("Injection failed: " + message, null);
        return InjectResult.failed(message, trace);
    }

    private static boolean bool(Object o) {
        return o instanceof Boolean b && b;
    }

    private static String str(Object o, String fallback) {
        return o == null ? fallback : o.toString();
    }

    private static double num(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0;
    }
}
