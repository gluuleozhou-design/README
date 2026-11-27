package dev.wraith.agent;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Parses the single {@code String} of agent arguments that the JVM hands to {@code premain} /
 * {@code agentmain}.
 *
 * <p>The grammar is a flat, URL-safe list of {@code key=value} pairs separated by {@code ;}, for
 * example:</p>
 *
 * <pre>client=/path/to/wraith-1.0.0.jar;mode=attach;log=/tmp/wraith/agent.log;handshake=/tmp/wraith/hs-123.json</pre>
 *
 * <p>Values are percent-decoded so paths with spaces or semicolons survive the trip through the
 * attach protocol (which is a plain, un-escaped string). Unknown keys are preserved and forwarded
 * to the injected client, so new client options never require an agent change.</p>
 *
 * <p>Recognised keys:</p>
 * <ul>
 *   <li>{@code client}    — absolute path to the Wraith client jar to load (required for real use)</li>
 *   <li>{@code mode}      — {@code premain}, {@code attach} or {@code auto} (informational)</li>
 *   <li>{@code log}       — file the agent mirrors its log into</li>
 *   <li>{@code handshake} — file the agent writes its {@link InjectionReport} into for the injector</li>
 *   <li>{@code bootstrap} — {@code true}/{@code false}; whether to invoke the client entry point
 *       (default {@code true})</li>
 * </ul>
 */
public final class AgentOptions {

    private final Map<String, String> values;

    private AgentOptions(Map<String, String> values) {
        this.values = values;
    }

    public static AgentOptions parse(String raw) {
        Map<String, String> map = new LinkedHashMap<>();
        if (raw != null && !raw.isBlank()) {
            for (String part : raw.split(";")) {
                if (part.isBlank()) {
                    continue;
                }
                int eq = part.indexOf('=');
                if (eq < 0) {
                    map.put(decode(part.trim()), "");
                } else {
                    String key = decode(part.substring(0, eq).trim());
                    String val = decode(part.substring(eq + 1).trim());
                    map.put(key, val);
                }
            }
        }
        return new AgentOptions(map);
    }

    /** Encodes a value so it can be embedded safely in the {@code ;}/{@code =} delimited arg string. */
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

    private static String decode(String value) {
        if (value.indexOf('%') < 0) {
            return value;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%' && i + 2 < value.length()) {
                try {
                    int code = Integer.parseInt(value.substring(i + 1, i + 3), 16);
                    sb.append((char) code);
                    i += 2;
                    continue;
                } catch (NumberFormatException ignored) {
                    // fall through and keep the literal %
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    public String get(String key) {
        return values.get(key);
    }

    public String getOrDefault(String key, String fallback) {
        String v = values.get(key);
        return v == null ? fallback : v;
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }

    public boolean flag(String key, boolean fallback) {
        String v = values.get(key);
        if (v == null || v.isBlank()) {
            return fallback;
        }
        return v.equalsIgnoreCase("true") || v.equals("1") || v.equalsIgnoreCase("yes");
    }

    public Path clientJar() {
        String v = values.get("client");
        return (v == null || v.isBlank()) ? null : Path.of(v);
    }

    public Path logFile() {
        String v = values.get("log");
        return (v == null || v.isBlank()) ? null : Path.of(v);
    }

    public Path handshakeFile() {
        String v = values.get("handshake");
        return (v == null || v.isBlank()) ? null : Path.of(v);
    }

    /** Snapshot of all key/value pairs, in insertion order. */
    public Map<String, String> asMap() {
        return new LinkedHashMap<>(values);
    }

    @Override
    public String toString() {
        // redact nothing — these are only local paths and flags, but keep it compact
        return values.toString();
    }
}
