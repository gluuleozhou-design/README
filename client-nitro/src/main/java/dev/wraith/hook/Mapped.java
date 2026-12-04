package dev.wraith.hook;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The one place the reflect edition names Minecraft's own fields and methods.
 * <p>
 * Mixin rewrites the names it's given (its {@code @Accessor("timesPressed")}) through a refmap, so
 * the same source works whether the game runs on named mappings (a dev workspace) or the
 * intermediary names a shipped jar is remapped to. Plain reflection has no refmap, so this class
 * does the same job by hand: every lookup is given both the <b>named</b> name (what a dev runtime
 * uses) and the <b>intermediary</b> name (what a production jar uses), and
 * {@link MappingResolver} turns the intermediary name into whatever the current runtime calls it.
 * <p>
 * Every name in {@code Names} carries its 1.21.4 intermediary name (filled from yarn's 1.21.4
 * mappings and checked against Fabric's published intermediary file), so lookups resolve in a
 * shipped game as well as a dev workspace. If a lookup by the runtime name still misses, the named
 * name is tried as well before giving up.
 *
 * @see Names
 */
public final class Mapped {
    private Mapped() {}

    private static final MappingResolver RESOLVER = FabricLoader.getInstance().getMappingResolver();
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /** The runtime name of a field, from its intermediary name (or the named one in a dev runtime). */
    public static String fieldName(String interOwner, String intermediary, String named, String desc) {
        if (intermediary != null) {
            try {
                return RESOLVER.mapFieldName("intermediary", interOwner, intermediary, desc);
            } catch (Throwable ignored) {
            }
        }
        return named;
    }

    /** The runtime name of a method, from its intermediary name (or the named one in a dev runtime). */
    public static String methodName(String interOwner, String intermediary, String named, String desc) {
        if (intermediary != null) {
            try {
                return RESOLVER.mapMethodName("intermediary", interOwner, intermediary, desc);
            } catch (Throwable ignored) {
            }
        }
        return named;
    }

    /** A field anywhere in the class's hierarchy, made accessible. */
    public static Field field(Class<?> owner, String runtimeName) {
        for (Class<?> c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(runtimeName);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new IllegalStateException("No field " + runtimeName + " on " + owner.getName());
    }

    /** The field by its runtime name, or by its named name if that misses. */
    private static Field field(Class<?> owner, String interOwner, String intermediary, String named, String desc) {
        String runtime = fieldName(interOwner, intermediary, named, desc);
        try {
            return field(owner, runtime);
        } catch (IllegalStateException e) {
            if (runtime.equals(named)) throw e;
            return field(owner, named);
        }
    }

    /** A getter handle: {@code (owner) -> value}. */
    public static MethodHandle getter(Class<?> owner, String interOwner, String intermediary, String named, String desc) {
        try {
            return LOOKUP.unreflectGetter(field(owner, interOwner, intermediary, named, desc));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A setter handle: {@code (owner, value) -> void}. */
    public static MethodHandle setter(Class<?> owner, String interOwner, String intermediary, String named, String desc) {
        try {
            return LOOKUP.unreflectSetter(field(owner, interOwner, intermediary, named, desc));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A method handle for a (possibly private) method, by its name and parameter types. */
    public static MethodHandle method(Class<?> owner, String interOwner, String intermediary, String named, String desc,
                                      Class<?>... params) {
        String runtime = methodName(interOwner, intermediary, named, desc);
        for (String name : runtime.equals(named) ? new String[]{runtime} : new String[]{runtime, named}) {
            for (Class<?> c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    Method m = c.getDeclaredMethod(name, params);
                    m.setAccessible(true);
                    return LOOKUP.unreflect(m);
                } catch (NoSuchMethodException ignored) {
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("No method " + runtime + " on " + owner.getName());
    }
}
