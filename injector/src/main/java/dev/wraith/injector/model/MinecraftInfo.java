package dev.wraith.injector.model;

import java.nio.file.Path;

/**
 * What the injector could work out about a running Minecraft instance from its command line.
 * Any field may be {@code null}/"unknown" — discovery is best-effort and never guesses.
 *
 * @param version      the Minecraft version, e.g. {@code 1.21.4}, or {@code "unknown"}
 * @param loader       the mod loader in play: {@code fabric}, {@code quilt}, {@code vanilla}, {@code lunar}, ...
 * @param launcher     the launcher that started it: {@code prism}, {@code multimc}, {@code vanilla}, ...
 * @param gameDir      the game directory ({@code --gameDir}) if present
 * @param instanceDir  the enclosing launcher instance directory if one could be inferred
 */
public record MinecraftInfo(
        String version,
        String loader,
        String launcher,
        Path gameDir,
        Path instanceDir) {

    public boolean fabricFamily() {
        return loader != null && (loader.equals("fabric") || loader.equals("quilt"));
    }
}
