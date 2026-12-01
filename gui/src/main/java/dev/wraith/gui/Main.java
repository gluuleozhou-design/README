package dev.wraith.gui;

import dev.wraith.injector.core.Platform;
import javafx.application.Application;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;

/**
 * Plain launcher entry point.
 *
 * <p>Deliberately does <em>not</em> extend {@link Application}: launching through a non-Application
 * {@code main} is what lets the JavaFX app start from the classpath without tripping the "JavaFX
 * runtime components are missing" check that fires when an {@code Application} subclass is the main
 * class. All the real UI lives in {@link WraithLauncherApp}.</p>
 *
 * <p>Anything that escapes startup (a missing native, a module problem, a toolkit failure) is
 * written to {@code startup-error.log} next to the normal log, so a packaged build never dies
 * completely silently.</p>
 */
public final class Main {
    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((th, ex) -> writeStartupError(ex));
        try {
            Application.launch(WraithLauncherApp.class, args);
        } catch (Throwable t) {
            writeStartupError(t);
            throw t;
        }
    }

    private static void writeStartupError(Throwable t) {
        try {
            Path p = Platform.logFile().getParent().resolve("startup-error.log");
            Files.createDirectories(p.getParent());
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            Files.writeString(p, OffsetDateTime.now() + "  [main]\n" + sw + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            // last resort — nothing else we can safely do here.
        }
    }

    private Main() {
    }
}
