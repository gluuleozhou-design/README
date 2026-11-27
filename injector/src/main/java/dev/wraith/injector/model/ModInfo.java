package dev.wraith.injector.model;

import java.util.List;

/**
 * The parts of a {@code fabric.mod.json} the injector cares about.
 *
 * @param id              the mod id (e.g. {@code wraith})
 * @param name            the display name
 * @param version         the version string (may be a {@code ${...}} placeholder in dev jars)
 * @param minecraftRange  the declared Minecraft dependency range, or {@code null}
 * @param loaderRange     the declared fabricloader dependency range, or {@code null}
 * @param clientEntrypoints the declared {@code client} entrypoints
 * @param mixinConfigs    the declared mixin config files
 */
public record ModInfo(
        String id,
        String name,
        String version,
        String minecraftRange,
        String loaderRange,
        List<String> clientEntrypoints,
        List<String> mixinConfigs) {
}
