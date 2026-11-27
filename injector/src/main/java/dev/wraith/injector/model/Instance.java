package dev.wraith.injector.model;

import java.nio.file.Path;

/**
 * A launcher-managed Minecraft instance the client can be installed into (pre-launch mode).
 *
 * @param name       the instance's display name
 * @param launcher   which launcher owns it: {@code prism}, {@code multimc}, {@code vanilla}
 * @param gameDir    the {@code .minecraft} directory of the instance
 * @param modsDir    the mods directory (may not exist yet)
 * @param loader     the detected mod loader: {@code fabric}, {@code quilt}, {@code vanilla}, {@code unknown}
 * @param mcVersion  the Minecraft version, or {@code "unknown"}
 * @param compatible whether the client jar is compatible with this instance (set by the compat check)
 */
public record Instance(
        String name,
        String launcher,
        Path gameDir,
        Path modsDir,
        String loader,
        String mcVersion,
        boolean compatible) {

    public Instance withCompatible(boolean c) {
        return new Instance(name, launcher, gameDir, modsDir, loader, mcVersion, c);
    }

    public boolean fabricFamily() {
        return loader != null && (loader.equals("fabric") || loader.equals("quilt"));
    }
}
