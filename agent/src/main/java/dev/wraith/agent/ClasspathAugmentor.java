package dev.wraith.agent;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Path;
import java.util.jar.JarFile;

/**
 * Grafts the Wraith client jar onto the right classloader so the game can actually see it.
 *
 * <p>This is the subtle heart of runtime injection. On a Fabric game the classes we care about are
 * owned by Knot's classloader, not the system loader; a mod loaded by the system loader can never
 * reference {@code net.minecraft.*} because the system loader cannot see Minecraft. So the client
 * jar has to land on the <em>same</em> loader that defines the game, or a child that can see both.</p>
 *
 * <p>The augmentor tries, in order of fidelity:</p>
 * <ol>
 *   <li><b>fabric-knot</b> — ask Fabric's own launcher to extend its classpath
 *       ({@code FabricLauncherBase.getLauncher().addToClassPath(path)}). This is the supported,
 *       mapping-aware route and is what a cleanly installed mod effectively does.</li>
 *   <li><b>reflect-addurl</b> — reflectively invoke an {@code addURL(URL)} / {@code addUrlFwd(URL)}
 *       on the game loader (covers URLClassLoader-based and older Knot variants).</li>
 *   <li><b>system-append</b> — {@link Instrumentation#appendToSystemClassLoaderSearch(JarFile)}.
 *       Correct for vanilla/non-Fabric targets and for client code that never touches Minecraft
 *       types; a reliable last resort.</li>
 * </ol>
 *
 * <p>Whatever succeeds, {@link Result#loader} is the loader the agent should use to load the
 * client's {@link InjectedEntry}.</p>
 */
final class ClasspathAugmentor {

    static final class Result {
        final ClassLoader loader;
        final String strategy;

        Result(ClassLoader loader, String strategy) {
            this.loader = loader;
            this.strategy = strategy;
        }
    }

    private ClasspathAugmentor() {
    }

    static Result augment(Instrumentation inst, Path clientJar, EnvProbe.Environment env, AgentLog log) {
        if (clientJar == null) {
            log.warn("No client jar supplied; classpath left unchanged");
            return new Result(env.gameClassLoader, "none");
        }
        Path jar = clientJar.toAbsolutePath();

        if (env.onFabric()) {
            ClassLoader knot = env.gameClassLoader;
            if (tryFabricLauncher(jar, log)) {
                return new Result(knot, "fabric-knot");
            }
            if (tryReflectiveAddUrl(knot, jar, log)) {
                return new Result(knot, "reflect-addurl");
            }
            log.warn("Fabric present but neither the launcher nor reflection could extend Knot's "
                    + "classpath; falling back to the system loader (game types may be unreachable)");
        } else {
            // Non-Fabric: the game loader may itself be a URLClassLoader we can extend.
            if (env.gameClassLoader != null && tryReflectiveAddUrl(env.gameClassLoader, jar, log)) {
                return new Result(env.gameClassLoader, "reflect-addurl");
            }
        }

        if (trySystemAppend(inst, jar, log)) {
            return new Result(ClassLoader.getSystemClassLoader(), "system-append");
        }
        log.error("All classpath-augmentation strategies failed for " + jar, null);
        return new Result(env.gameClassLoader, "failed");
    }

    private static boolean tryFabricLauncher(Path jar, AgentLog log) {
        // FabricLauncherBase.getLauncher().addToClassPath(Path, String...) across Fabric versions.
        for (String launcherClass : new String[]{
                "net.fabricmc.loader.impl.launch.FabricLauncherBase",
                "net.fabricmc.loader.launch.common.FabricLauncherBase"}) {
            try {
                Class<?> base = Class.forName(launcherClass, false, pickLoader());
                Method getLauncher = base.getMethod("getLauncher");
                Object launcher = getLauncher.invoke(null);
                if (launcher == null) {
                    continue;
                }
                Method add = findMethod(launcher.getClass(), "addToClassPath", Path.class, String[].class);
                if (add == null) {
                    add = findMethod(launcher.getClass(), "addToClassPath", Path.class);
                }
                if (add == null) {
                    continue;
                }
                add.setAccessible(true);
                if (add.getParameterCount() == 2) {
                    add.invoke(launcher, jar, new String[0]);
                } else {
                    add.invoke(launcher, jar);
                }
                log.info("Extended Fabric classpath via " + launcherClass + ".addToClassPath");
                return true;
            } catch (ClassNotFoundException notThisVersion) {
                // try the next candidate class name
            } catch (Throwable t) {
                log.warn("Fabric launcher classpath extension failed (" + launcherClass + "): " + t);
            }
        }
        return false;
    }

    private static boolean tryReflectiveAddUrl(ClassLoader loader, Path jar, AgentLog log) {
        if (loader == null) {
            return false;
        }
        URL url;
        try {
            url = jar.toUri().toURL();
        } catch (Exception e) {
            log.warn("Could not form a URL for " + jar + ": " + e);
            return false;
        }
        // Walk the loader and its superclasses for a URL-adding method Fabric/URLClassLoader expose.
        for (Class<?> k = loader.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (String name : new String[]{"addUrlFwd", "addURL", "addUrl"}) {
                try {
                    Method m = k.getDeclaredMethod(name, URL.class);
                    m.setAccessible(true);
                    m.invoke(loader, url);
                    log.info("Extended " + k.getSimpleName() + " classpath via " + name + "(URL)");
                    return true;
                } catch (NoSuchMethodException ignored) {
                    // keep searching
                } catch (Throwable t) {
                    log.warn("Reflective " + name + " on " + k.getName() + " failed: " + t);
                }
            }
        }
        return false;
    }

    private static boolean trySystemAppend(Instrumentation inst, Path jar, AgentLog log) {
        try (JarFile jf = new JarFile(jar.toFile())) {
            inst.appendToSystemClassLoaderSearch(jf);
            log.info("Appended " + jar + " to the system classloader search");
            return true;
        } catch (Throwable t) {
            log.warn("appendToSystemClassLoaderSearch failed: " + t);
            return false;
        }
    }

    private static Method findMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (NoSuchMethodException e) {
            for (Class<?> k = owner; k != null; k = k.getSuperclass()) {
                try {
                    return k.getDeclaredMethod(name, params);
                } catch (NoSuchMethodException ignored) {
                    // keep walking up
                }
            }
            return null;
        }
    }

    private static ClassLoader pickLoader() {
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        return ctx != null ? ctx : ClassLoader.getSystemClassLoader();
    }
}
