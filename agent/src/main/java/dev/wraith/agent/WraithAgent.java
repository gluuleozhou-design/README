package dev.wraith.agent;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The Wraith runtime-injection agent.
 *
 * <p>This is the class the JVM calls when the agent is loaded, by either route:</p>
 * <ul>
 *   <li>{@link #premain} — the game was launched with {@code -javaagent:wraith-agent.jar=...}. We run
 *       <em>before</em> the game's classes load, which is the strongest position: Fabric's mixin
 *       pass still lies ahead, so every hook applies with full power.</li>
 *   <li>{@link #agentmain} — the injector attached to an already-running game and loaded us via the
 *       Attach API. We run live, inside the game, and do as much as the current class-loading state
 *       still allows.</li>
 * </ul>
 *
 * <p>Both routes share one pipeline: parse options → probe the JVM → install the instrumentation
 * surface → graft the client jar onto the game's classloader → hand control to the client's
 * {@link InjectedEntry} → write a structured {@link InjectionReport} back for the injector. The
 * agent deliberately knows nothing about Minecraft; all game-specific work happens behind the
 * reflective {@code InjectedEntry} boundary, inside the client jar where the game types resolve.</p>
 */
public final class WraithAgent {

    /** The entry point the client jar must publish for the agent to hand off to it. */
    static final String CLIENT_ENTRY = "dev.wraith.agent.InjectedEntry";
    static final String CLIENT_ENTRY_METHOD = "inject";

    private static final AtomicBoolean ENGAGED = new AtomicBoolean(false);

    private WraithAgent() {
    }

    /** Pre-launch injection (strongest): {@code java -javaagent:wraith-agent.jar=client=...,...}. */
    public static void premain(String args, Instrumentation inst) {
        engage("premain", args, inst);
    }

    /** Runtime attach injection: loaded into a live JVM by the injector via the Attach API. */
    public static void agentmain(String args, Instrumentation inst) {
        engage("agentmain", args, inst);
    }

    private static void engage(String phase, String args, Instrumentation inst) {
        AgentOptions opts = AgentOptions.parse(args);
        AgentLog log = new AgentLog(opts.logFile());
        InjectionReport report = new InjectionReport();
        report.phase = phase;
        Path clientJar = opts.clientJar();
        report.clientJar = clientJar == null ? "" : clientJar.toString();
        WraithTransformer transformer = null;

        try {
            if (!ENGAGED.compareAndSet(false, true)) {
                log.warn("Wraith agent is already engaged in this JVM; ignoring repeat " + phase);
                report.ok = true;
                report.message = "already-engaged";
                report.transcript = log.transcript();
                report.writeTo(opts.handshakeFile(), log);
                return;
            }

            log.info("Wraith agent engaging (" + phase + ") with options " + opts);

            EnvProbe.Environment env = EnvProbe.probe(inst, log);
            report.fabricPresent = env.fabricLoader;
            report.fabricMixinsPresent = env.fabricMixins;
            report.targetClassLoader = env.gameClassLoaderName;
            report.loadedClassCount = env.loadedClassCount;
            log.info("Environment: fabric=" + env.fabricLoader + " mixins=" + env.fabricMixins
                    + " gameLoaded=" + env.minecraftClassesLoaded + " loader=" + env.gameClassLoaderName
                    + " classes=" + env.loadedClassCount);

            // Install the generic instrumentation surface (retransform-capable where supported).
            transformer = new WraithTransformer(log);
            boolean canRetransform = inst.isRetransformClassesSupported();
            inst.addTransformer(transformer, canRetransform);
            log.info("Instrumentation surface installed (retransform=" + canRetransform + ")");

            // Decide the honest capability picture before touching the client.
            assessCapabilities(report, phase, env, canRetransform);

            if (!opts.flag("bootstrap", true)) {
                log.info("bootstrap=false: environment prepared, client entry not invoked");
                report.ok = true;
                report.message = "prepared-no-bootstrap";
                finish(report, log, opts);
                return;
            }

            // Graft the client jar onto the loader that can resolve game types.
            ClasspathAugmentor.Result graft = ClasspathAugmentor.augment(inst, clientJar, env, log);
            report.classpathStrategy = graft.strategy;
            if (graft.strategy.equals("failed")) {
                report.ok = false;
                report.message = "classpath-augmentation-failed";
                ENGAGED.set(false); // nothing was loaded — let the user retry
                removeTransformer(inst, transformer, log); // leave no transformer behind on a no-op
                finish(report, log, opts);
                return;
            }

            // Keep the client's own logging inside Wraith: make its Log4j logger non-additive so its
            // lines never bubble up to the game console the launcher (Prism, …) is reading, and mirror
            // them into the injector's own log instead. Done reflectively against the game's Log4j, so
            // it works for any client build with no client-side change.
            LogQuieter.quiet(graft.loader, log, log);

            // Hand control to the client's injected entry point (lives inside the client jar).
            String clientStatus = invokeClientEntry(graft.loader, inst, opts, log);
            report.clientStatus = clientStatus == null ? "" : clientStatus;
            report.ok = clientStatus != null;
            report.message = clientStatus != null ? "injected" : "client-entry-unavailable";
            log.info("Injection " + (report.ok ? "succeeded" : "incomplete") + ": " + report.message);
            if (!report.ok) {
                // The client never actually took control (e.g. the jar is not a runtime-injection
                // build / publishes no InjectedEntry). Don't mark the JVM "engaged" on a failure that
                // did nothing — otherwise a retry short-circuits to a misleading "already-engaged".
                ENGAGED.set(false);
            }

            // No breadcrumbs: the client is in control now and carries its own hooks (mixins are
            // applied by Fabric at launch; any post-attach bytecode editing the client wants, it
            // installs itself on the Instrumentation it was handed). The agent's own generic
            // pass-through transformer has served its purpose as a liveness probe — remove it so a
            // completed injection leaves no lingering Wraith transformer on the class-loading path.
            removeTransformer(inst, transformer, log);
        } catch (Throwable fatal) {
            report.ok = false;
            report.message = "fatal: " + fatal;
            log.error("Fatal error during injection", fatal);
            ENGAGED.set(false); // allow a retry after a hard failure
            removeTransformer(inst, transformer, log); // don't strand our transformer after a failure
        } finally {
            finish(report, log, opts);
        }
    }

    /**
     * Removes the agent's generic pass-through transformer from the JVM once it is no longer needed,
     * so injection leaves nothing of ours on the class-load path. Null-safe and never throws: a
     * cleanup step must never be the thing that fails an otherwise-successful injection.
     */
    private static void removeTransformer(Instrumentation inst, WraithTransformer transformer, AgentLog log) {
        if (inst == null || transformer == null) {
            return;
        }
        try {
            long seen = transformer.seenCount();
            long fresh = transformer.freshSinceInstall();
            boolean removed = inst.removeTransformer(transformer);
            log.info("Instrumentation transformer removed (" + (removed ? "ok" : "was-not-registered")
                    + "; it observed " + seen + " class loads, " + fresh + " fresh since attach) — "
                    + "no Wraith transformer remains on the class-load path");
        } catch (Throwable t) {
            log.warn("Could not remove the agent transformer (left installed): " + t);
        }
    }

    private static void assessCapabilities(InjectionReport report, String phase,
                                           EnvProbe.Environment env, boolean canRetransform) {
        boolean preLaunch = phase.equals("premain");
        // Mixin-powered hooks (killaura, esp, HUD via mixin, etc.)
        if (preLaunch) {
            report.capability("mixin-hooks",
                    env.fabricMixins || env.fabricLoader
                            ? "full (applied at launch)"
                            : "unavailable (no Fabric/Mixin on classpath)");
        } else if (env.minecraftClassesLoaded) {
            report.capability("mixin-hooks",
                    "pre-applied-only (game classes already loaded; new mixins cannot graft)");
        } else {
            report.capability("mixin-hooks", "full (attached before game classes loaded)");
        }
        // Event-driven + tick/frame/HUD systems can start late on a Fabric game.
        report.capability("live-systems",
                env.fabricLoader ? "available (late tick/frame/HUD registration)" : "limited");
        report.capability("post-attach-bytecode",
                canRetransform ? "available (retransform supported)" : "unavailable");
    }

    private static String invokeClientEntry(ClassLoader loader, Instrumentation inst,
                                            AgentOptions opts, AgentLog log) {
        try {
            Class<?> entry = Class.forName(CLIENT_ENTRY, true, loader);
            Method inject = entry.getMethod(CLIENT_ENTRY_METHOD, Instrumentation.class, Map.class);
            Map<String, String> optionMap = opts.asMap();
            Object result = inject.invoke(null, inst, optionMap);
            return result == null ? "ok" : result.toString();
        } catch (ClassNotFoundException e) {
            log.warn("Client entry " + CLIENT_ENTRY + " not found on " + describe(loader)
                    + " — the client jar may not be a runtime-injection build, or the classpath "
                    + "graft did not reach the game loader.");
            return null;
        } catch (NoSuchMethodException e) {
            log.error("Client entry found but has no " + CLIENT_ENTRY_METHOD
                    + "(Instrumentation, Map) method", e);
            return null;
        } catch (InvocationTargetException e) {
            log.error("Client entry threw during injection", e.getCause() == null ? e : e.getCause());
            return null;
        } catch (Throwable t) {
            log.error("Could not invoke client entry", t);
            return null;
        }
    }

    private static void finish(InjectionReport report, AgentLog log, AgentOptions opts) {
        report.transcript = log.transcript();
        report.writeTo(opts.handshakeFile(), log);
    }

    private static String describe(ClassLoader cl) {
        return cl == null ? "bootstrap" : cl.getClass().getName();
    }

    /**
     * Allows a standalone {@code java -jar wraith-agent.jar} to print what the agent is and how to
     * use it, instead of doing nothing. The agent is not meant to be run as a normal program.
     */
    public static void main(String[] args) {
        System.out.println("""
            Wraith runtime-injection agent
            ------------------------------
            This jar is a java.lang.instrument agent, not a standalone program. Use it one of two ways:

              Pre-launch (strongest, full mixin support):
                java -javaagent:wraith-agent.jar=client=/path/to/wraith.jar  ... -jar minecraft...

              Runtime attach (into a running game):
                use the Wraith injector / launcher, which attaches to the game process and
                loads this agent via the Java Attach API.

            Agent options (semicolon-separated key=value): client, mode, log, handshake, bootstrap
            """);
    }
}
