package dev.wraith.gui;

import javafx.application.Application;

/**
 * Plain launcher entry point.
 *
 * <p>Deliberately does <em>not</em> extend {@link Application}: launching through a non-Application
 * {@code main} is what lets the JavaFX app start from the classpath without tripping the "JavaFX
 * runtime components are missing" check that fires when an {@code Application} subclass is the main
 * class. All the real UI lives in {@link WraithLauncherApp}.</p>
 */
public final class Main {
    public static void main(String[] args) {
        Application.launch(WraithLauncherApp.class, args);
    }

    private Main() {
    }
}
