package dev.wraith.injector.core;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Native dynamic attach — a dependency-free replacement for the Java Attach API
 * ({@code com.sun.tools.attach.VirtualMachine}).
 *
 * <p>Behind {@link #loadAgent} is a small native library ({@code wraith_attach.dll} / {@code
 * libwraith_attach.so}) that speaks the HotSpot attach protocol directly — on Windows via
 * {@code CreateRemoteThread} + {@code JVM_EnqueueOperation}, on Linux via the {@code .attach_pid}
 * trigger file, {@code SIGQUIT} and the {@code .java_pid} Unix socket. Both ask the target JVM to
 * load the standard {@code instrument} agent with our agent jar and options, exactly as the Attach
 * API does under the hood, so the Wraith agent's {@code agentmain} runs identically.</p>
 *
 * <p>This class only reports whether the attach <em>command</em> could be delivered; the success of
 * the injection itself is read from the agent's handshake file, the same as the Attach-API path. If
 * the native library can't be loaded, or an attach returns an {@code ERR:} status, the caller
 * ({@link Attacher}) automatically falls back to the Attach API.</p>
 */
public final class NativeAttach {

    private static volatile Boolean available;              // null = not yet attempted
    private static volatile String status = "not loaded";

    private NativeAttach() {
    }

    /**
     * Loads the native library, from an explicit file if given (preferred) else the library path.
     * Idempotent and safe to call repeatedly; the outcome is cached.
     *
     * @return {@code true} if the native library is loaded and {@link #loadAgent} can be called.
     */
    public static synchronized boolean load(Path libFile) {
        if (available != null) {
            return available;
        }
        try {
            if (libFile != null && Files.isRegularFile(libFile)) {
                System.load(libFile.toAbsolutePath().toString());
                status = "loaded from " + libFile.toAbsolutePath();
            } else {
                System.loadLibrary("wraith_attach");
                status = "loaded from library path";
            }
            available = Boolean.TRUE;
        } catch (Throwable t) {
            available = Boolean.FALSE;
            status = "unavailable: " + t;
        }
        return available;
    }

    public static boolean isAvailable() {
        return Boolean.TRUE.equals(available);
    }

    /** Human-readable load status, for diagnostics. */
    public static String status() {
        return status;
    }

    /**
     * Attaches to {@code pid} and asks it to load {@code agentJarAbsolutePath} with {@code options}.
     *
     * @return {@code "OK:<response>"} when the load command was delivered (the agent's
     *         {@code agentmain} has run — read the handshake for the real result), or
     *         {@code "ERR:<message>"} when the attach could not be performed. Throws only on a hard
     *         JNI/linkage fault, which the caller treats as "fall back to the Attach API".
     */
    public static native String loadAgent(String pid, String agentJarAbsolutePath, String options);
}
