package dev.wraith.agent;

import dev.wraith.util.Log;
import net.minecraft.client.MinecraftClient;
import net.minecraft.resource.ResourcePackCompatibility;
import net.minecraft.resource.ResourcePackInfo;
import net.minecraft.resource.ResourcePackManager;
import net.minecraft.resource.ResourcePackPosition;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.resource.ResourcePackProvider;
import net.minecraft.resource.ResourcePackSource;
import net.minecraft.resource.ZipResourcePack;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.text.Text;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Makes Wraith's own game resources (its {@code assets/wraith/...} sounds, fonts and textures) usable
 * after a <em>runtime</em> (Attach) injection.
 *
 * <p>When the client is installed as a normal mod, Fabric registers the jar's {@code assets/} as a
 * resource pack at launch, so the game's resource reload picks up {@code wraith:} sounds and fonts.
 * A live Attach happens <em>after</em> that reload, so the game never saw our assets — which is why
 * the log fills with "Unable to play unknown soundEvent: wraith:ui.*" and "font 'wraith:body_4' is
 * not loaded". Here we close that gap: we register the injected jar as a resource pack on the live
 * {@link ResourcePackManager} and ask the game to reload resources, so the sound and font managers
 * pick up our namespace exactly as they would for an installed mod.</p>
 *
 * <p>The pack is marked <em>required</em> (always on, never shown as a user-toggle and not written to
 * {@code options.txt}), so this stays true to Attach's "nothing written to disk" promise. All of this
 * is best-effort: any failure is logged and injection continues — Wraith still runs, just with the
 * vanilla font and no custom UI sounds.</p>
 */
final class RuntimeAssets {

    /** Stable id for our runtime pack; kept distinct from any on-disk pack. */
    private static final String PACK_ID = "wraith_runtime";

    private static volatile boolean registered = false;

    private RuntimeAssets() {
    }

    /**
     * Registers the injected jar as a live resource pack and triggers a resource reload.
     *
     * @return a future that completes when the reload finishes (or an already-complete future if there
     *         was nothing to do / registration failed) — never {@code null}, so callers can always
     *         chain client bootstrap after it.
     */
    static CompletableFuture<Void> ensureLoaded(MinecraftClient mc, Map<String, String> options) {
        try {
            if (registered) {
                return CompletableFuture.completedFuture(null);
            }
            Path jar = clientJarPath(options);
            if (jar == null || !Files.isRegularFile(jar)) {
                Log.warn("Runtime assets: injected jar path unavailable; custom sounds/fonts will be missing");
                return CompletableFuture.completedFuture(null);
            }

            ResourcePackManager rpm = mc.getResourcePackManager();
            ResourcePackProfile profile = buildProfile(jar);
            addProvider(rpm, consumer -> consumer.accept(profile));
            rpm.scanPacks();
            registered = true;
            Log.info("Runtime assets: registered Wraith resource pack from {}; reloading game resources",
                    jar.getFileName());
            CompletableFuture<Void> reload = mc.reloadResources();
            return reload != null ? reload : CompletableFuture.completedFuture(null);
        } catch (Throwable t) {
            Log.error("Runtime assets: could not register Wraith resource pack "
                    + "(custom sounds/fonts will be missing); Wraith still runs", t);
            return CompletableFuture.completedFuture(null);
        }
    }

    /**
     * Builds a pack profile backed by the injected jar. We supply the {@link ResourcePackProfile.Metadata}
     * ourselves and force it compatible, so it works even though the jar carries no {@code pack.mcmeta}
     * (Fabric mods normally don't — their metadata is synthesised at launch).
     */
    private static ResourcePackProfile buildProfile(Path jar) {
        ResourcePackInfo info = new ResourcePackInfo(
                PACK_ID,
                Text.literal("Wraith Runtime Assets"),
                ResourcePackSource.BUILTIN,
                Optional.empty());
        ResourcePackProfile.PackFactory factory = new ZipResourcePack.ZipBackedFactory(jar);
        ResourcePackProfile.Metadata metadata = new ResourcePackProfile.Metadata(
                Text.literal("Wraith runtime assets (sounds, fonts, textures)"),
                ResourcePackCompatibility.COMPATIBLE,
                FeatureFlags.DEFAULT_ENABLED_FEATURES,
                List.of());
        ResourcePackPosition position = new ResourcePackPosition(
                true,                                        // required: always enabled, not persisted
                ResourcePackProfile.InsertionPosition.TOP,   // sit above vanilla so our assets win
                false);                                      // not a fixed position
        return new ResourcePackProfile(info, factory, metadata, position);
    }

    /**
     * Adds a provider to the manager. The vanilla {@code providers} set is immutable
     * ({@code Set.of(...)}), so we locate it by type (robust against obfuscated field names) and swap
     * in a mutable copy that includes ours.
     */
    @SuppressWarnings("unchecked")
    private static void addProvider(ResourcePackManager rpm, ResourcePackProvider provider) throws Exception {
        Field providersField = null;
        for (Field f : ResourcePackManager.class.getDeclaredFields()) {
            if (Set.class.isAssignableFrom(f.getType())) {
                providersField = f;
                break;
            }
        }
        if (providersField == null) {
            throw new NoSuchFieldException("ResourcePackManager has no provider Set field");
        }
        providersField.setAccessible(true);
        Set<ResourcePackProvider> current = (Set<ResourcePackProvider>) providersField.get(rpm);
        Set<ResourcePackProvider> replacement = new LinkedHashSet<>();
        if (current != null) {
            replacement.addAll(current);
        }
        replacement.add(provider);
        providersField.set(rpm, replacement);
    }

    /** The injected jar: the agent passes it as {@code client=...}; fall back to our own code source. */
    private static Path clientJarPath(Map<String, String> options) {
        String p = options == null ? null : options.get("client");
        if (p != null && !p.isBlank()) {
            return Path.of(p);
        }
        try {
            Path self = Path.of(RuntimeAssets.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(self)) {
                return self;
            }
        } catch (Throwable ignored) {
            // no usable code-source location; nothing more we can do
        }
        return null;
    }
}
