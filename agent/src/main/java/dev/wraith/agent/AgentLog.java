package dev.wraith.agent;

import java.io.IOException;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Dependency-free logging for the agent.
 *
 * <p>The agent runs inside a foreign JVM (Minecraft) where we cannot assume SLF4J, Log4j or any
 * particular logging framework is on a classloader we can see. So this writes to {@code stderr}
 * (which Minecraft's launcher captures into its own log) and, when a log path is supplied, mirrors
 * every line to a file the injector can read back. Every line is also retained in memory so the
 * handshake report can include the full transcript.</p>
 *
 * <p>All methods are safe to call from any thread and never throw: a logger that fails must never
 * take the host game down with it.</p>
 */
public final class AgentLog {

    private static final String PREFIX = "[WRAITH-AGENT] ";

    private final PrintStream console;
    private final Path file;
    private final List<String> transcript = new ArrayList<>();
    private final Object lock = new Object();

    AgentLog(Path file) {
        this.console = System.err;
        this.file = file;
        if (file != null) {
            try {
                Files.createDirectories(file.toAbsolutePath().getParent());
            } catch (Exception ignored) {
                // best effort; file logging simply won't happen
            }
        }
    }

    /** A logger that only writes to the console (used before options are parsed). */
    static AgentLog console() {
        return new AgentLog(null);
    }

    public void info(String message) {
        write("INFO ", message, null);
    }

    public void warn(String message) {
        write("WARN ", message, null);
    }

    public void error(String message, Throwable t) {
        write("ERROR", message, t);
    }

    private void write(String level, String message, Throwable t) {
        String stamp = OffsetDateTime.now().toString();
        String line = stamp + "  " + level + "  " + message;
        synchronized (lock) {
            transcript.add(line);
            try {
                console.println(PREFIX + level.trim() + "  " + message);
                if (t != null) {
                    t.printStackTrace(console);
                }
            } catch (Throwable ignored) {
                // never let logging break the host
            }
            if (file != null) {
                try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    w.write(line);
                    w.write(System.lineSeparator());
                    if (t != null) {
                        w.write(stackToString(t));
                        w.write(System.lineSeparator());
                    }
                } catch (IOException ignored) {
                    // file logging is best effort
                }
            }
        }
    }

    /** The full in-memory transcript, newest last. */
    public List<String> transcript() {
        synchronized (lock) {
            return new ArrayList<>(transcript);
        }
    }

    private static String stackToString(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable cur = t; cur != null; cur = cur.getCause()) {
            sb.append(cur).append('\n');
            for (StackTraceElement e : cur.getStackTrace()) {
                sb.append("    at ").append(e).append('\n');
            }
            if (cur.getCause() != null) {
                sb.append("  Caused by: ");
            }
        }
        return sb.toString();
    }
}
