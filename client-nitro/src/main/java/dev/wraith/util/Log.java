package dev.wraith.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Tagged logging: every line starts with [WRAITH]. */
public final class Log {
    private static final Logger LOGGER = LoggerFactory.getLogger("Wraith");

    private Log() {}

    public static void info(String msg, Object... args) { LOGGER.info("[WRAITH] " + msg, args); }

    public static void debug(String msg, Object... args) { LOGGER.debug("[WRAITH] " + msg, args); }

    public static void warn(String msg, Object... args) { LOGGER.warn("[WRAITH] " + msg, args); }

    public static void error(String msg, Throwable t) { LOGGER.error("[WRAITH] " + msg, t); }
}
