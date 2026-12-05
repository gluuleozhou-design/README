package dev.wraith.agent;

import dev.wraith.util.Log;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.FontManager;
import net.minecraft.resource.LifecycledResourceManager;
import net.minecraft.resource.NamespaceResourceManager;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourcePackCompatibility;
import net.minecraft.resource.ResourcePackInfo;
import net.minecraft.resource.ResourcePackManager;
import net.minecraft.resource.ResourcePackPosition;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.resource.ResourcePackProvider;
import net.minecraft.resource.ResourcePackSource;
import net.minecraft.resource.ResourceReloader;
import net.minecraft.resource.ResourceType;
import net.minecraft.resource.ZipResourcePack;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.text.Text;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Makes Wraith's own game resources (its {@code assets/wraith/...} sounds, fonts and textures) usable
 * after a <em>runtime</em> (Attach) injection.
 *
 * <p>When the client is installed as a normal mod, Fabric registers the jar's {@code assets/} as a
 * resource pack at launch, so the game's resource reload picks up {@code wraith:} sounds and fonts.
 * A live Attach happens <em>after</em> that reload, so the game never saw our assets — hence "Unable
 * to play unknown soundEvent: wraith:ui.*" and "font 'wraith:body_4' is not loaded".</p>
 *
 * <p><b>How we close the gap — direct resource-manager injection.</b> Rather than register a vanilla
 * resource pack and trigger a full game reload (a loading-screen flash), we open the injected jar as a
 * {@link ZipResourcePack} and splice it straight into the live {@link ResourceManager}: the active
 * manager's per-namespace sub-managers get our pack added, and then only the two consumers that need
 * it — the {@code SoundManager} and {@code FontManager} — are reloaded in place, synchronously, on the
 * client thread. No pack UI entry, no options.txt write, no full reload. If anything about that
 * surgery fails (a future game version moves these internals), we fall back to the robust pack +
 * {@code reloadResources()} path so sounds/fonts still come up.</p>
 */
final class RuntimeAssets {

    /** Stable id for our runtime pack; kept distinct from any on-disk pack. */
    private static final String PACK_ID = "wraith_runtime";

    private static volatile boolean registered = false;

    private RuntimeAssets() {
    }

    /**
     * Makes the injected jar's assets live. Returns a future that completes when assets are ready (it
     * is already complete for the direct path, which is synchronous), so callers can chain client
     * bootstrap after it. Never {@code null}; never throws.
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

            // Preferred: splice straight into the live resource manager, no full reload.
            try {
                injectDirect(mc, openPack(jar));
                registered = true;
                Log.info("Runtime assets: injected {} directly into the live resource manager "
                        + "(sound + font managers refreshed in place)", jar.getFileName());
                return CompletableFuture.completedFuture(null);
            } catch (Throwable direct) {
                Log.warn("Runtime assets: direct resource-manager injection unavailable ("
                        + direct + "); falling back to resource-pack reload");
            }

            // Fallback: register as a resource pack and reload (the proven path).
            CompletableFuture<Void> reload = injectViaPack(mc, jar);
            registered = true;
            return reload != null ? reload : CompletableFuture.completedFuture(null);
        } catch (Throwable t) {
            Log.error("Runtime assets: could not make Wraith resources live "
                    + "(custom sounds/fonts will be missing); Wraith still runs", t);
            return CompletableFuture.completedFuture(null);
        }
    }

    // ───────────────────────── direct injection ─────────────────────────

    /**
     * Splices the pack into the active {@link ResourceManager} and reloads only the sound and font
     * managers. All reflection is by field <em>type</em> (robust against obfuscated field names); the
     * only Minecraft method calls are on public, Loom-remapped API.
     */
    private static void injectDirect(MinecraftClient mc, ResourcePack pack) throws Exception {
        ResourceManager rm = mc.getResourceManager();
        Object active = readFieldByType(rm, LifecycledResourceManager.class);
        if (active == null) {
            throw new IllegalStateException("no active resource manager yet");
        }
        @SuppressWarnings("unchecked")
        Map<String, NamespaceResourceManager> subManagers =
                (Map<String, NamespaceResourceManager>) readFieldByType(active, Map.class);
        if (subManagers == null) {
            throw new IllegalStateException("active manager has no sub-managers");
        }

        Set<String> namespaces = pack.getNamespaces(ResourceType.CLIENT_RESOURCES);
        if (namespaces.isEmpty()) {
            throw new IllegalStateException("pack exposes no client-resource namespaces");
        }
        for (String ns : namespaces) {
            NamespaceResourceManager nsm = subManagers.get(ns);
            if (nsm == null) {
                nsm = new NamespaceResourceManager(ResourceType.CLIENT_RESOURCES, ns);
                subManagers.put(ns, nsm);  // the active manager's sub-manager map is a mutable HashMap
            }
            nsm.addPack(pack);
        }

        // Refresh exactly the consumers of our assets, in place and synchronously.
        reloadInPlace(mc.getSoundManager(), rm);
        reloadInPlace((ResourceReloader) readFieldByType(mc, FontManager.class), rm);
    }

    /** Runs a single reloader to completion on the current thread against the given manager. */
    private static void reloadInPlace(ResourceReloader reloader, ResourceManager rm) {
        ResourceReloader.Synchronizer sync = new ResourceReloader.Synchronizer() {
            @Override
            public <T> CompletableFuture<T> whenPrepared(T preparationResult) {
                return CompletableFuture.completedFuture(preparationResult);
            }
        };
        Executor inline = Runnable::run;  // prepare + apply both run inline on this (client) thread
        // getNow surfaces any failure (so ensureLoaded can fall back) and is safe: inline executors
        // mean the future is already complete when reload() returns.
        reloader.reload(sync, rm, inline, inline).getNow(null);
    }

    // ───────────────────────── pack fallback ─────────────────────────

    private static CompletableFuture<Void> injectViaPack(MinecraftClient mc, Path jar) throws Exception {
        ResourcePackManager rpm = mc.getResourcePackManager();
        ResourcePackProfile profile = buildProfile(jar);
        addProvider(rpm, consumer -> consumer.accept(profile));
        rpm.scanPacks();
        Log.info("Runtime assets: registered Wraith resource pack from {}; reloading game resources",
                jar.getFileName());
        return mc.reloadResources();
    }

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
                true, ResourcePackProfile.InsertionPosition.TOP, false);
        return new ResourcePackProfile(info, factory, metadata, position);
    }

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

    // ───────────────────────── shared helpers ─────────────────────────

    /** Opens the injected jar as a client resource pack (no pack.mcmeta required). */
    private static ResourcePack openPack(Path jar) {
        ResourcePackInfo info = new ResourcePackInfo(
                PACK_ID,
                Text.literal("Wraith Runtime Assets"),
                ResourcePackSource.BUILTIN,
                Optional.empty());
        return new ZipResourcePack.ZipBackedFactory(jar).open(info);
    }

    /** First non-static field (walking up the hierarchy) whose type is assignable to {@code type}. */
    private static Object readFieldByType(Object owner, Class<?> type) throws Exception {
        for (Class<?> c = owner.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                if (type.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f.get(owner);
                }
            }
        }
        throw new NoSuchFieldException("No field of type " + type.getName()
                + " on " + owner.getClass().getName());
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
            // no usable code-source location
        }
        return null;
    }
}
