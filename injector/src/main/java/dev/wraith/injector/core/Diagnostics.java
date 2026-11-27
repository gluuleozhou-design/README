package dev.wraith.injector.core;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Injector-side logging and a live event stream.
 *
 * <p>Every meaningful step (discovery, validation, attach, install) is logged to a rotating file
 * under the user data directory <em>and</em> pushed to any registered listener, so the GUI and the
 * CLI can show the same timeline the log file records. Nothing here throws.</p>
 */
public final class Diagnostics {

    /** A single log line with severity. */
    public record Line(String level, String message, OffsetDateTime at) {
        @Override
        public String toString() {
            return at + "  " + level + "  " + message;
        }
    }

    private final Path logFile;
    private final List<Consumer<Line>> listeners = new ArrayList<>();
    private final Object lock = new Object();

    public Diagnostics(Path logFile) {
        this.logFile = logFile;
        if (logFile != null) {
            try {
                Files.createDirectories(logFile.toAbsolutePath().getParent());
            } catch (Exception ignored) {
                // best effort
            }
        }
    }

    /** A diagnostics sink that only keeps an in-memory tail (used in tests and headless runs). */
    public static Diagnostics inMemory() {
        return new Diagnostics(null);
    }

    public void onLine(Consumer<Line> listener) {
        synchronized (lock) {
            listeners.add(listener);
        }
    }

    public void info(String message) {
        emit("INFO ", message);
    }

    public void warn(String message) {
        emit("WARN ", message);
    }

    public void error(String message, Throwable t) {
        emit("ERROR", t == null ? message : message + " — " + t);
    }

    private void emit(String level, String message) {
        Line line = new Line(level.trim(), message, OffsetDateTime.now());
        List<Consumer<Line>> snapshot;
        synchronized (lock) {
            snapshot = new ArrayList<>(listeners);
            if (logFile != null) {
                try (Writer w = Files.newBufferedWriter(logFile, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    w.write(line.toString());
                    w.write(System.lineSeparator());
                } catch (IOException ignored) {
                    // file logging is best effort
                }
            }
        }
        for (Consumer<Line> l : snapshot) {
            try {
                l.accept(line);
            } catch (Throwable ignored) {
                // a bad listener must not break logging
            }
        }
    }

    public Path logFile() {
        return logFile;
    }
}
