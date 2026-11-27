package dev.wraith.injector.model;

import java.nio.file.Path;

/**
 * The outcome of a pre-launch install into a Minecraft instance.
 *
 * @param ok              whether the install completed
 * @param mode            {@code mods} (dropped into the mods folder) or {@code javaagent} (wrapper)
 * @param installedPath   where the client/agent landed, or {@code null}
 * @param removeAfterClose whether the install is marked to be removed when the game next closes
 * @param message         a human-readable summary
 */
public record InstallResult(
        boolean ok,
        String mode,
        Path installedPath,
        boolean removeAfterClose,
        String message) {
}
