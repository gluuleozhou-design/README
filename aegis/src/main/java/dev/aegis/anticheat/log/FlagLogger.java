package dev.aegis.anticheat.log;

import dev.aegis.anticheat.check.Text;
import dev.aegis.anticheat.violation.Flag;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Writes every flag to a daily file, on its own thread so the server never waits for the disk. */
public final class FlagLogger {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final int CLOSE_TIMEOUT_SECONDS = 5;

    private final Path directory;
    private final Logger logger;
    private final BlockingQueue<Flag> queue = new LinkedBlockingQueue<>();
    private final Thread thread;
    private volatile boolean enabled = true;
    private volatile boolean closing;

    private BufferedWriter writer;
    private LocalDate openDay;
    private boolean failureReported;

    public FlagLogger(Path directory, Logger logger) {
        this.directory = directory;
        this.logger = logger;
        this.thread = new Thread(this::run, "AEGIS flag log");
        this.thread.setDaemon(true);
    }

    public void start() {
        thread.start();
    }

    public void configure(boolean logToFile) {
        enabled = logToFile;
    }

    public void log(Flag flag) {
        if (enabled && !closing) {
            queue.add(flag);
        }
    }

    /** Writes what is still queued, then stops. */
    public void close() {
        closing = true;
        thread.interrupt();
        try {
            thread.join(TimeUnit.SECONDS.toMillis(CLOSE_TIMEOUT_SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void run() {
        while (true) {
            Flag flag;
            try {
                flag = closing ? queue.poll() : queue.take();
            } catch (InterruptedException e) {
                continue; // only close() interrupts; the loop then drains what is left
            }
            if (flag == null) {
                break;
            }
            write(flag);
        }
        closeWriter();
    }

    private void write(Flag flag) {
        try {
            ZonedDateTime time = Instant.ofEpochMilli(flag.timeMillis()).atZone(ZoneId.systemDefault());
            if (writer == null || !time.toLocalDate().equals(openDay)) {
                closeWriter();
                Files.createDirectories(directory);
                openDay = time.toLocalDate();
                writer = Files.newBufferedWriter(directory.resolve("flags-" + openDay + ".log"),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            writer.write(line(flag, time));
            writer.newLine();
            if (queue.isEmpty()) {
                writer.flush();
            }
            failureReported = false;
        } catch (IOException e) {
            if (!failureReported) {
                failureReported = true;
                logger.log(Level.WARNING, "Could not write the flag log; alerts still reach chat.", e);
            }
        }
    }

    static String line(Flag flag, ZonedDateTime time) {
        return Text.format("%s | %s (%s) | %s [%s] | VL %d | %dms | %.1f TPS | %s | %s | %s | %s",
            TIME.format(time), flag.playerName(), flag.playerId(), flag.check().displayName(), flag.check().category().label(),
            flag.violationLevel(), flag.ping(), flag.tps(), flag.reason(), flag.details(), flag.context(), flag.location());
    }

    private void closeWriter() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException e) {
                logger.log(Level.WARNING, "Could not close the flag log.", e);
            }
            writer = null;
        }
    }
}
