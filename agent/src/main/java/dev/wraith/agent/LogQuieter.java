package dev.wraith.agent;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;

/**
 * Keeps the Wraith client's logging out of the host game's console — and therefore out of the game
 * launcher that spawned it (Prism, MultiMC, the vanilla launcher, …) — and routes it into the
 * Wraith-owned log instead, so every Wraith line lives in the injector's own files rather than
 * seeping into a launcher window with a {@code [WRAITH]} tag.
 *
 * <p>The client logs through SLF4J, which on a Minecraft game is bound to Log4j2; its lines flow to
 * a Log4j logger named {@code "Wraith"} that, by default, is <em>additive</em> and so bubbles up to
 * the root console appender the launcher is reading. This class, entirely by reflection against the
 * game's own Log4j2 (no compile-time Log4j dependency, so it works against any game/Log4j version and
 * needs no change to already-built client jars), does two things to that one logger:</p>
 * <ol>
 *   <li>marks it <b>non-additive</b>, so its events stop propagating to the root/console appenders
 *       the launcher captures; and</li>
 *   <li>attaches a tiny forwarding appender that mirrors those events into the agent's own log
 *       ({@link AgentLog}), the file the injector already reads back — so the lines are kept, just in
 *       Wraith's own log rather than the launcher's.</li>
 * </ol>
 *
 * <p>It never touches the root logger or any other logger, so the game's own logging is unchanged.
 * Every step is guarded: if Log4j isn't present, isn't the core implementation, or anything throws,
 * the host's logging is left exactly as it was and the game is never put at risk.</p>
 */
final class LogQuieter {

    /** The logger name the Wraith client logs through (see the client's {@code dev.wraith.util.Log}). */
    private static final String WRAITH_LOGGER = "Wraith";

    private LogQuieter() {
    }

    /**
     * Routes the {@code "Wraith"} logger into the injector's log and off the game console.
     *
     * @param preferredLoader the loader that can resolve the game's Log4j (the client's loader); other
     *                        loaders are tried as fallbacks
     * @param capture         the agent log to mirror captured client lines into (may be {@code null}
     *                        to only silence the console leak)
     * @return a short status for the handshake: {@code captured}, {@code silenced},
     *         {@code log4j-absent}, {@code log4j-core-absent} or {@code error}
     */
    static String quiet(ClassLoader preferredLoader, AgentLog capture, AgentLog log) {
        try {
            ClassLoader cl = resolveLog4jLoader(preferredLoader);
            if (cl == null) {
                return "log4j-absent";
            }

            Class<?> logManager = Class.forName("org.apache.logging.log4j.LogManager", false, cl);
            Class<?> ctxClass = Class.forName("org.apache.logging.log4j.core.LoggerContext", false, cl);

            // LoggerContext ctx = (LoggerContext) LogManager.getContext(cl, false);
            Object ctx = logManager.getMethod("getContext", ClassLoader.class, boolean.class)
                    .invoke(null, cl, false);
            if (!ctxClass.isInstance(ctx)) {
                // A non-core backend (e.g. the no-op SubstituteLoggerContext, or log4j-to-slf4j) —
                // nothing we can reconfigure. Leave it be.
                return "log4j-core-absent";
            }

            Class<?> configClass = Class.forName(
                    "org.apache.logging.log4j.core.config.Configuration", false, cl);
            Class<?> loggerConfigClass = Class.forName(
                    "org.apache.logging.log4j.core.config.LoggerConfig", false, cl);

            Object config = ctxClass.getMethod("getConfiguration").invoke(ctx);

            // Ensure there is a LoggerConfig that is *specifically* "Wraith" and not an inherited
            // ancestor (root). getLoggerConfig returns the nearest ancestor when none is specific, and
            // we must never flip additivity on root.
            Object wraithCfg = configClass.getMethod("getLoggerConfig", String.class)
                    .invoke(config, WRAITH_LOGGER);
            String foundName = String.valueOf(loggerConfigClass.getMethod("getName").invoke(wraithCfg));
            if (!WRAITH_LOGGER.equals(foundName)) {
                Object created = createWraithLoggerConfig(cl, loggerConfigClass, config, configClass);
                if (created != null) {
                    configClass.getMethod("addLogger", String.class, loggerConfigClass)
                            .invoke(config, WRAITH_LOGGER, created);
                    wraithCfg = created;
                }
            }

            // Non-additive: the one change that stops the launcher leak.
            loggerConfigClass.getMethod("setAdditive", boolean.class).invoke(wraithCfg, false);

            // Mirror the (now console-free) lines into the Wraith log the injector reads.
            String status = "silenced";
            if (capture != null) {
                Object appender = buildForwardingAppender(cl, capture, log);
                if (appender != null) {
                    Class<?> appenderClass = Class.forName(
                            "org.apache.logging.log4j.core.Appender", false, cl);
                    Class<?> levelClass = Class.forName(
                            "org.apache.logging.log4j.Level", false, cl);
                    Class<?> filterClass = Class.forName(
                            "org.apache.logging.log4j.core.Filter", false, cl);
                    configClass.getMethod("addAppender", appenderClass).invoke(config, appender);
                    loggerConfigClass
                            .getMethod("addAppender", appenderClass, levelClass, filterClass)
                            .invoke(wraithCfg, appender, null, null);
                    status = "captured";
                }
            }

            ctxClass.getMethod("updateLoggers").invoke(ctx);
            log.info("Wraith client logger kept out of the game console (" + status + ")");
            return status;
        } catch (Throwable t) {
            // Logging reconfiguration must never take the host game down — leave it untouched.
            log.warn("Could not re-route the Wraith logger; host logging left as-is: " + t);
            return "error";
        }
    }

    /** First loader that can resolve log4j-core, trying the client loader and the usual fallbacks. */
    private static ClassLoader resolveLog4jLoader(ClassLoader preferred) {
        ClassLoader[] candidates = {
                preferred,
                Thread.currentThread().getContextClassLoader(),
                LogQuieter.class.getClassLoader(),
                ClassLoader.getSystemClassLoader()
        };
        for (ClassLoader cl : candidates) {
            if (cl == null) {
                continue;
            }
            try {
                Class.forName("org.apache.logging.log4j.core.LoggerContext", false, cl);
                return cl;
            } catch (Throwable ignored) {
                // try the next candidate
            }
        }
        return null;
    }

    /**
     * Builds a dedicated, non-additive {@code LoggerConfig} named "Wraith". Uses the stable
     * {@code LoggerConfig.Builder} where available, falling back to a direct constructor.
     */
    private static Object createWraithLoggerConfig(ClassLoader cl, Class<?> loggerConfigClass,
                                                   Object config, Class<?> configClass) {
        Class<?> levelClass;
        Object levelAll;
        try {
            levelClass = Class.forName("org.apache.logging.log4j.Level", false, cl);
            levelAll = levelClass.getField("ALL").get(null);
        } catch (Throwable t) {
            levelClass = null;
            levelAll = null;
        }

        // Preferred: the plugin builder (method names are stable on modern 2.x).
        try {
            Object builder = loggerConfigClass.getMethod("newBuilder").invoke(null);
            Class<?> builderClass = builder.getClass();
            invokeBuilderSetter(builderClass, builder, new String[]{"setLoggerName", "withLoggerName"},
                    new Class<?>[]{String.class}, WRAITH_LOGGER);
            invokeBuilderSetter(builderClass, builder, new String[]{"setAdditivity", "withAdditivity"},
                    new Class<?>[]{boolean.class}, Boolean.FALSE);
            if (levelClass != null && levelAll != null) {
                invokeBuilderSetter(builderClass, builder, new String[]{"setLevel", "withLevel"},
                        new Class<?>[]{levelClass}, levelAll);
            }
            invokeBuilderSetter(builderClass, builder, new String[]{"setConfig", "withConfig"},
                    new Class<?>[]{configClass}, config);
            Object built = builderClass.getMethod("build").invoke(builder);
            if (built != null) {
                return built;
            }
        } catch (Throwable ignored) {
            // fall back to a constructor
        }

        // Fallback: LoggerConfig(String name, Level level, boolean additive) — long-standing ctor.
        try {
            if (levelClass != null && levelAll != null) {
                return loggerConfigClass
                        .getConstructor(String.class, levelClass, boolean.class)
                        .newInstance(WRAITH_LOGGER, levelAll, false);
            }
        } catch (Throwable ignored) {
            // give up — caller will just setAdditive(false) on the inherited config as a last resort
        }
        return null;
    }

    private static void invokeBuilderSetter(Class<?> builderClass, Object builder, String[] names,
                                            Class<?>[] params, Object arg) throws Exception {
        for (String name : names) {
            try {
                Method m = builderClass.getMethod(name, params);
                m.invoke(builder, arg);
                return;
            } catch (NoSuchMethodException ignored) {
                // try the next spelling
            }
        }
        throw new NoSuchMethodException(names[0] + " (and aliases) not found on " + builderClass);
    }

    /**
     * A minimal Log4j {@code Appender} (via {@link Proxy}) that forwards each event's rendered message
     * into the agent log. It reports itself permanently started and filters nothing; every method is
     * answered so Log4j never sees a null where it needs a value.
     */
    private static Object buildForwardingAppender(ClassLoader cl, AgentLog capture, AgentLog log) {
        try {
            Class<?> appenderClass = Class.forName(
                    "org.apache.logging.log4j.core.Appender", false, cl);
            Class<?> stateClass = Class.forName(
                    "org.apache.logging.log4j.core.LifeCycle$State", false, cl);
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object started = Enum.valueOf((Class) stateClass, "STARTED");

            InvocationHandler handler = (proxy, method, args) -> {
                switch (method.getName()) {
                    case "append":
                        forward(args == null ? null : args[0], capture);
                        return null;
                    case "getName":
                        return "WraithCapture";
                    case "isStarted":
                        return Boolean.TRUE;
                    case "isStopped":
                        return Boolean.FALSE;
                    case "getState":
                        return started;
                    case "ignoreExceptions":
                        return Boolean.TRUE;
                    case "equals":
                        return proxy == (args == null ? null : args[0]);
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "toString":
                        return "WraithCaptureAppender";
                    default:
                        // start/stop/initialize/getLayout/getHandler/setHandler, Filterable.*, etc.
                        Class<?> rt = method.getReturnType();
                        if (rt == boolean.class) {
                            return Boolean.FALSE;   // hasFilter / isFiltered / isStopped-like
                        }
                        return null;                // void methods and object getters
                }
            };
            return Proxy.newProxyInstance(appenderClass.getClassLoader(),
                    new Class<?>[]{appenderClass}, handler);
        } catch (Throwable t) {
            log.warn("Could not build the Wraith capture appender (lines will be silenced): " + t);
            return null;
        }
    }

    /** Reflectively render a Log4j {@code LogEvent} to a line and hand it to the agent log. */
    private static void forward(Object logEvent, AgentLog capture) {
        if (logEvent == null) {
            return;
        }
        try {
            Object level = logEvent.getClass().getMethod("getLevel").invoke(logEvent);
            Object message = logEvent.getClass().getMethod("getMessage").invoke(logEvent);
            String rendered = message == null ? "" : String.valueOf(
                    message.getClass().getMethod("getFormattedMessage").invoke(message));
            String lvl = level == null ? "INFO" : String.valueOf(level);
            Object thrown = null;
            try {
                thrown = logEvent.getClass().getMethod("getThrown").invoke(logEvent);
            } catch (Throwable ignored) {
                // optional
            }
            String line = "[client] " + rendered;
            if (thrown instanceof Throwable t) {
                capture.error(line, t);
            } else if ("WARN".equals(lvl)) {
                capture.warn(line);
            } else if ("ERROR".equals(lvl) || "FATAL".equals(lvl)) {
                capture.error(line, null);
            } else {
                capture.info(line);
            }
        } catch (Throwable ignored) {
            // A capture failure must never disturb the game's logging path.
        }
    }
}
