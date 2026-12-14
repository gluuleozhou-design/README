package dev.wraith.agent;

import java.io.IOException;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Dependency-free logging for the agent.
 *
 * <p>The agent runs inside a foreign JVM (Minecraft) where we cannot assume SLF4J, Log4j or any
 * particular logging framework is on a classloader we can see. So every line is retained in memory
 * (the handshake report carries the full transcript back to the injector, which shows it in the
 * Wraith app's log panel) and, when a log path is supplied, mirrored to a file the injector can read
 * back. It does <em>not</em> write to {@code stderr} by default, because that would surface agent
 * lines in the game launcher's own console (e.g. Prism) instead of in the Wraith app; pass
 * {@code -Dwraith.agent.console=true} to also echo locally for debugging.</p>
 *
 * <p>All methods are safe to call from any thread and never throw: a logger that fails must never
 * take the host game down with it.</p>
 */
public final class AgentLog {

    private static final String PREFIX = "[WRAITH-AGENT] ";

    /**
     * Upper bound on the in-memory transcript. The injection report carries the transcript back once,
     * but this log also captures the injected client's own lines (see {@code LogQuieter}) for the life
     * of the game, so the buffer is capped and keeps the most recent lines; the full history still
     * goes to {@link #file}.
     */
    private static final int MAX_TRANSCRIPT = 5000;

    private final PrintStream console;
    private final Path file;
    private final ArrayDeque<String> transcript = new ArrayDeque<>();
    private final Object lock = new Object();

    AgentLog(Path file) {
        // We run inside the game JVM, so writing to System.err would surface every agent line in the
        // game launcher's own console (e.g. Prism). Keep the agent silent there by default — the full
        // transcript is carried back to the injector and shown in the Wraith app's log panel instead,
        // so all Wraith logs live in one place. Set -Dwraith.agent.console=true to also echo locally.
        this.console = Boolean.getBoolean("wraith.agent.console") ? System.err : null;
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
            transcript.addLast(line);
            while (transcript.size() > MAX_TRANSCRIPT) {
                transcript.removeFirst();
            }
            if (console != null) {
                try {
                    console.println(PREFIX + level.trim() + "  " + message);
                    if (t != null) {
                        t.printStackTrace(console);
                    }
                } catch (Throwable ignored) {
                    // never let logging break the host
                }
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
