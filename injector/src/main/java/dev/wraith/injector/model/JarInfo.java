package dev.wraith.injector.model;

import java.nio.file.Path;

/**
 * The result of inspecting a candidate client jar before it is ever injected.
 *
 * <p>Validation is a precondition for a solid injector: refusing a corrupt, non-jar or wrong-kind
 * file up front is what stops the injector from handing garbage to a live game.</p>
 *
 * @param path             the file inspected
 * @param valid            whether it is a readable ZIP/JAR
 * @param sizeBytes        file size
 * @param sha256           lowercase hex SHA-256 of the file, or {@code null} if it couldn't be read
 * @param hasFabricModJson whether a {@code fabric.mod.json} is present
 * @param mod              parsed mod metadata, or {@code null}
 * @param runtimeInjectable whether the jar publishes the agent handoff class ({@code InjectedEntry})
 * @param isAgentJar       whether the jar's manifest declares it a java agent (Premain/Agent-Class)
 * @param error            a human-readable reason the jar was rejected, or {@code null}
 */
public record JarInfo(
        Path path,
        boolean valid,
        long sizeBytes,
        String sha256,
        boolean hasFabricModJson,
        ModInfo mod,
        boolean runtimeInjectable,
        boolean isAgentJar,
        String error) {

    public String shortHash() {
        return sha256 == null ? "—" : sha256.substring(0, Math.min(12, sha256.length()));
    }

    public String sizeHuman() {
        if (sizeBytes < 1024) {
            return sizeBytes + " B";
        }
        if (sizeBytes < 1024 * 1024) {
            return (sizeBytes / 1024) + " KB";
        }
        return String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0));
    }
}
