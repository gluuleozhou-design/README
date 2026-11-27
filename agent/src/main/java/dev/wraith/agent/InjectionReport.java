package dev.wraith.agent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The structured result the agent writes back to the injector after it runs.
 *
 * <p>The injector launches the agent across a process boundary (the Attach API, or a {@code
 * -javaagent} flag) and otherwise gets only an exit code. So the agent drops a small JSON file at
 * the {@code handshake} path describing exactly what happened: which phase ran, whether Fabric was
 * present, which classloader hosted the game, how many classes were already loaded (which bounds
 * what live mixin work is possible), the per-capability verdict, and the full log transcript.</p>
 *
 * <p>JSON is written by hand to keep the agent free of third-party dependencies. The injector reads
 * it back with its own minimal JSON parser.</p>
 */
public final class InjectionReport {

    boolean ok;
    String phase = "unknown";          // "premain" | "agentmain"
    boolean fabricPresent;
    boolean fabricMixinsPresent;
    String targetClassLoader = "";
    String classpathStrategy = "none"; // how the client jar was made reachable
    String clientJar = "";
    int loadedClassCount;
    String clientStatus = "";          // the string returned by InjectedEntry.inject(...)
    String message = "";
    long timestampMillis = System.currentTimeMillis();
    final Map<String, String> capabilities = new LinkedHashMap<>();
    List<String> transcript = List.of();

    /** Records a capability verdict, e.g. {@code capability("live-tick", "available")}. */
    public void capability(String name, String verdict) {
        capabilities.put(name, verdict);
    }

    /** Serialises to JSON and writes it to {@code path}. Never throws. */
    public void writeTo(Path path, AgentLog log) {
        if (path == null) {
            return;
        }
        try {
            Files.createDirectories(path.toAbsolutePath().getParent());
            Files.write(path, toJson().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            if (log != null) {
                log.error("Could not write handshake report to " + path, e);
            }
        }
    }

    public String toJson() {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\n");
        kv(sb, "ok", ok).append(",\n");
        kv(sb, "phase", phase).append(",\n");
        kv(sb, "fabricPresent", fabricPresent).append(",\n");
        kv(sb, "fabricMixinsPresent", fabricMixinsPresent).append(",\n");
        kv(sb, "targetClassLoader", targetClassLoader).append(",\n");
        kv(sb, "classpathStrategy", classpathStrategy).append(",\n");
        kv(sb, "clientJar", clientJar).append(",\n");
        kv(sb, "loadedClassCount", loadedClassCount).append(",\n");
        kv(sb, "clientStatus", clientStatus).append(",\n");
        kv(sb, "message", message).append(",\n");
        kv(sb, "timestampMillis", timestampMillis).append(",\n");

        sb.append("  \"capabilities\": {");
        int i = 0;
        for (Map.Entry<String, String> e : capabilities.entrySet()) {
            if (i++ > 0) {
                sb.append(',');
            }
            sb.append("\n    ").append(quote(e.getKey())).append(": ").append(quote(e.getValue()));
        }
        sb.append(capabilities.isEmpty() ? "}" : "\n  }").append(",\n");

        sb.append("  \"transcript\": [");
        for (int j = 0; j < transcript.size(); j++) {
            if (j > 0) {
                sb.append(',');
            }
            sb.append("\n    ").append(quote(transcript.get(j)));
        }
        sb.append(transcript.isEmpty() ? "]" : "\n  ]").append('\n');

        sb.append("}\n");
        return sb.toString();
    }

    private static StringBuilder kv(StringBuilder sb, String key, String value) {
        return sb.append("  ").append(quote(key)).append(": ").append(quote(value));
    }

    private static StringBuilder kv(StringBuilder sb, String key, boolean value) {
        return sb.append("  ").append(quote(key)).append(": ").append(value);
    }

    private static StringBuilder kv(StringBuilder sb, String key, long value) {
        return sb.append("  ").append(quote(key)).append(": ").append(value);
    }

    private static String quote(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"'  -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
