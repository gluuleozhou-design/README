package dev.wraith.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What Wraith couldn't set up this session (the custom font, a hook, a game member it reads),
 * each recorded once with why. Diagnostics' Health check lists them, and they go into
 * {@code wraith/compat.txt}, so a feature that quietly stopped working always has a reason on record.
 */
public final class Health {
    private Health() {}

    private static final Map<String, String> PROBLEMS = new LinkedHashMap<>();

    /** Records that {@code feature} isn't working, and why (the first reason is kept). */
    public static synchronized void problem(String feature, String why) {
        if (PROBLEMS.putIfAbsent(feature, why) == null) Log.warn("{} is off this session: {}", feature, why);
    }

    /** A problem that has since been sorted (e.g. the font loaded after a resource reload). */
    public static synchronized void fixed(String feature) { PROBLEMS.remove(feature); }

    public static synchronized Map<String, String> problems() { return new LinkedHashMap<>(PROBLEMS); }
}
