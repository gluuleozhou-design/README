package dev.wraith.agent;

import java.lang.instrument.Instrumentation;
import java.util.Map;

/**
 * The handoff point the Wraith injector/agent calls once this jar is live inside a running game.
 *
 * <p>The external {@code wraith-agent.jar} knows nothing about Minecraft. After it attaches to the
 * game and grafts this jar onto the game's classloader, it reflectively calls
 * {@link #inject(Instrumentation, Map)} — and from here on we are executing inside the game, with
 * every {@code net.minecraft.*} and Fabric type resolvable. This class is the one stable name the
 * agent depends on; everything version-specific lives behind it in {@link RuntimeInjection}.</p>
 *
 * <p>Contract (must not change without updating the agent): a {@code public static String
 * inject(java.lang.instrument.Instrumentation, java.util.Map)} that returns a short status string
 * and never throws. It must return quickly — the real work is marshalled onto the Minecraft client
 * thread, because touching the game off-thread would be unsafe.</p>
 *
 * <p>This is the <em>Reflect edition</em> of the client (mixin-free). The agent handoff is identical
 * to the main edition — the injector recognises the same {@code dev.wraith.agent.InjectedEntry}
 * class and the same {@code Wraith-Runtime-Injectable} manifest tag — but once control reaches
 * {@link RuntimeInjection}, Wraith's hooks come up the Reflect way (Fabric events, cached
 * {@code MethodHandle}s, GLFW/Netty wrappers) inside {@code WraithClient}, with no Mixin
 * environment to register against.</p>
 */
public final class InjectedEntry {

    private InjectedEntry() {
    }

    public static String inject(Instrumentation instrumentation, Map<String, String> options) {
        try {
            return RuntimeInjection.begin(instrumentation, options);
        } catch (Throwable t) {
            return "wraith: injection error: " + t;
        }
    }
}
