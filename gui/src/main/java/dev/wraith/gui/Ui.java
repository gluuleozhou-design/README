package dev.wraith.gui;

import javafx.application.Platform;

import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Background runner: run engine work off the FX thread, deliver the result back on it. */
final class Ui {

    private static final java.util.concurrent.ExecutorService POOL =
            Executors.newCachedThreadPool(daemonFactory());

    private Ui() {
    }

    /** Runs {@code work} off the FX thread, then delivers the result back on the FX thread. */
    static <T> void async(Supplier<T> work, Consumer<T> onDone) {
        POOL.submit(() -> {
            T result;
            try {
                result = work.get();
            } catch (Throwable t) {
                Platform.runLater(() -> onDone.accept(null));
                return;
            }
            Platform.runLater(() -> onDone.accept(result));
        });
    }

    private static ThreadFactory daemonFactory() {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, "wraith-gui-worker-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }
}
