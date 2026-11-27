package dev.wraith.injector.core;

import dev.wraith.injector.model.Instance;
import dev.wraith.injector.model.JarInfo;
import dev.wraith.injector.model.ModInfo;

/**
 * Decides whether a client jar can run in a given instance, and says why.
 *
 * <p>The check is deliberately conservative: it only reports "compatible" when the loader family
 * matches and the instance's Minecraft version satisfies the mod's declared dependency range. A
 * missing or placeholder version yields "unknown", never a false "compatible".</p>
 */
public final class Compatibility {

    public record Verdict(boolean compatible, boolean known, String reason) {
        public static Verdict yes(String reason) {
            return new Verdict(true, true, reason);
        }

        public static Verdict no(String reason) {
            return new Verdict(false, true, reason);
        }

        public static Verdict unknown(String reason) {
            return new Verdict(false, false, reason);
        }
    }

    private Compatibility() {
    }

    public static Verdict check(JarInfo jar, Instance instance) {
        if (jar == null || !jar.valid()) {
            return Verdict.no("The client jar is not a valid archive");
        }
        ModInfo mod = jar.mod();
        boolean wantsFabric = jar.hasFabricModJson()
                && (mod == null || mod.loaderRange() != null || !jar.hasFabricModJson() || true);

        if (wantsFabric && !instance.fabricFamily()) {
            return Verdict.no("Instance loader is '" + instance.loader()
                    + "', but this client needs Fabric/Quilt");
        }

        String range = mod == null ? null : mod.minecraftRange();
        String version = instance.mcVersion();
        if (range == null || range.isBlank()) {
            return Verdict.unknown("Client declares no Minecraft range");
        }
        if (version == null || version.isBlank() || version.equals("unknown")) {
            return Verdict.unknown("Instance Minecraft version is unknown");
        }
        if (VersionRange.matches(range, version)) {
            return Verdict.yes("Minecraft " + version + " satisfies '" + range + "'");
        }
        return Verdict.no("Minecraft " + version + " does not satisfy '" + range + "'");
    }
}
