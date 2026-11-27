package dev.wraith.agent;

import java.lang.instrument.Instrumentation;

/**
 * Inspects the JVM the agent has landed in, without loading any game class itself.
 *
 * <p>Everything the agent decides — which classloader to graft the client onto, whether mixins can
 * still apply, whether to bootstrap live or just hand off to Fabric — depends on an honest read of
 * the environment. The probe answers four questions:</p>
 *
 * <ol>
 *   <li>Is Fabric Loader present, and has the Mixin subsystem started? (If so, Fabric owns class
 *       transformation and we cooperate with it rather than fighting it.)</li>
 *   <li>Which {@link ClassLoader} actually defines the game classes? On Fabric that is Knot's
 *       loader, not the system loader, so grafting the client onto the system loader would leave it
 *       invisible to the game.</li>
 *   <li>Have the game's core classes already been loaded? Loaded classes can only be
 *       <em>retransformed</em> (method bodies swapped) — new fields, interfaces or mixin shadows
 *       cannot be added after the fact. This is the hard ceiling on live-attach.</li>
 *   <li>How many classes are loaded overall? A useful proxy for "fresh JVM (premain)" vs. "running
 *       game (attach)".</li>
 * </ol>
 */
final class EnvProbe {

    static final class Environment {
        boolean fabricLoader;
        boolean fabricMixins;
        boolean minecraftClassesLoaded;
        ClassLoader gameClassLoader;
        String gameClassLoaderName = "none";
        int loadedClassCount;

        boolean onFabric() {
            return fabricLoader;
        }
    }

    private static final String[] FABRIC_LOADER = {
        "net.fabricmc.loader.api.FabricLoader",
        "net.fabricmc.loader.impl.launch.knot.KnotClassLoader",
    };
    private static final String MIXINS = "org.spongepowered.asm.mixin.Mixins";
    private static final String[] MINECRAFT_MARKERS = {
        "net.minecraft.client.MinecraftClient",
        "net.minecraft.client.main.Main",
        "net.minecraft.class_310", // intermediary name for MinecraftClient
    };

    private EnvProbe() {
    }

    static Environment probe(Instrumentation inst, AgentLog log) {
        Environment env = new Environment();
        Class<?>[] loaded;
        try {
            loaded = inst.getAllLoadedClasses();
        } catch (Throwable t) {
            log.warn("getAllLoadedClasses() unavailable: " + t);
            loaded = new Class<?>[0];
        }
        env.loadedClassCount = loaded.length;

        for (Class<?> c : loaded) {
            String name = safeName(c);
            if (name == null) {
                continue;
            }
            if (!env.minecraftClassesLoaded && isMinecraft(name)) {
                env.minecraftClassesLoaded = true;
                if (env.gameClassLoader == null) {
                    env.gameClassLoader = c.getClassLoader();
                }
            }
            if (!env.fabricMixins && name.equals(MIXINS)) {
                env.fabricMixins = true;
            }
            if (!env.fabricLoader && (name.startsWith("net.fabricmc.loader."))) {
                env.fabricLoader = true;
                if (env.gameClassLoader == null && name.contains("KnotClassLoader")) {
                    env.gameClassLoader = c.getClassLoader();
                }
            }
        }

        // If a scan of loaded classes didn't settle it (e.g. very early premain), try resolving.
        if (!env.fabricLoader) {
            for (String fqn : FABRIC_LOADER) {
                if (resolvable(fqn)) {
                    env.fabricLoader = true;
                    break;
                }
            }
        }
        if (!env.fabricMixins && resolvable(MIXINS)) {
            env.fabricMixins = true;
        }

        if (env.gameClassLoader == null) {
            // Fall back to the Knot context loader if the game thread set one, else the system loader.
            ClassLoader ctx = Thread.currentThread().getContextClassLoader();
            env.gameClassLoader = ctx != null ? ctx : ClassLoader.getSystemClassLoader();
        }
        env.gameClassLoaderName = describeLoader(env.gameClassLoader);
        return env;
    }

    private static boolean isMinecraft(String name) {
        for (String m : MINECRAFT_MARKERS) {
            if (name.equals(m)) {
                return true;
            }
        }
        return false;
    }

    private static boolean resolvable(String fqn) {
        try {
            Class.forName(fqn, false, Thread.currentThread().getContextClassLoader());
            return true;
        } catch (Throwable a) {
            try {
                Class.forName(fqn, false, ClassLoader.getSystemClassLoader());
                return true;
            } catch (Throwable b) {
                return false;
            }
        }
    }

    private static String safeName(Class<?> c) {
        try {
            return c.getName();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String describeLoader(ClassLoader cl) {
        if (cl == null) {
            return "bootstrap";
        }
        String n = cl.getClass().getName();
        try {
            String named = cl.getName();
            if (named != null && !named.isBlank()) {
                return n + " (" + named + ")";
            }
        } catch (Throwable ignored) {
            // getName() may not exist on exotic loaders
        }
        return n;
    }
}
