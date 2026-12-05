package dev.wraith.agent;

import dev.wraith.WraithClient;
import dev.wraith.util.Log;
import net.minecraft.client.MinecraftClient;

import java.lang.instrument.Instrumentation;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The version-aware half of runtime injection: everything that touches live Minecraft state.
 *
 * <p>Kept separate from {@link InjectedEntry} so the agent's single stable contract ({@code
 * InjectedEntry.inject}) never has to change, while this class is free to evolve with the game.</p>
 *
 * <p>Two realities shape it:</p>
 * <ul>
 *   <li><b>Thread safety</b> — the game may only be touched from the client (render) thread, so all
 *       real work is marshalled there with {@link MinecraftClient#execute(Runnable)}.</li>
 *   <li><b>Timing</b> — if we were injected before {@code MinecraftClient} even exists (an early
 *       pre-launch agent), we wait for it on a daemon thread rather than failing.</li>
 * </ul>
 *
 * <p><b>Reflect edition.</b> Unlike the main (Mixin) edition, there is no live Mixin environment to
 * register a config against: every Wraith hook here is a plain-Java mechanism (Fabric events, cached
 * {@code MethodHandle}s, GLFW callback wrapping, a Netty pipeline handler). Those hooks are all
 * installed by {@link WraithClient} when it comes up — see {@code dev.wraith.hook.Hooks.install()} —
 * so runtime injection just has to bring {@code WraithClient} up on the client thread. The render-
 * pipeline-only features (Freelook, X-ray, the glow-outline ESP style) still require this edition's
 * own {@code -javaagent} and are independent of this handoff.</p>
 */
final class RuntimeInjection {

    private static final AtomicBoolean SCHEDULED = new AtomicBoolean(false);

    private RuntimeInjection() {
    }

    static String begin(Instrumentation instrumentation, Map<String, String> options) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) {
            deferUntilClientReady(instrumentation, options);
            return "wraith: deferred (Minecraft client not constructed yet)";
        }
        if (!SCHEDULED.compareAndSet(false, true)) {
            return "wraith: already scheduled";
        }
        mc.execute(() -> activate(instrumentation, options));
        return "wraith: scheduled on client thread";
    }

    private static void activate(Instrumentation instrumentation, Map<String, String> options) {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            // Register our jar's assets/ as a live resource pack and reload, so wraith: sounds and
            // fonts exist before the client UI uses them; then bring Wraith up on the client thread.
            RuntimeAssets.ensureLoaded(mc, options).whenComplete((v, ex) -> mc.execute(() -> {
                if (ex != null) {
                    Log.warn("Runtime assets reload ended with " + ex + "; continuing");
                }
                bootstrap();
            }));
        } catch (Throwable t) {
            Log.error("Runtime activation failed", t);
            SCHEDULED.set(false);
        }
    }

    private static void bootstrap() {
        try {
            boolean up = WraithClient.bootstrapFromAgent();
            Log.info("Runtime injection {}: Wraith is {}",
                    up ? "complete" : "incomplete", up ? "live" : "inactive");
        } catch (Throwable t) {
            Log.error("Runtime activation failed", t);
            SCHEDULED.set(false);
        }
    }

    private static void deferUntilClientReady(Instrumentation instrumentation, Map<String, String> options) {
        Thread watcher = new Thread(() -> {
            long deadline = System.currentTimeMillis() + 120_000L;
            while (System.currentTimeMillis() < deadline) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc != null) {
                    begin(instrumentation, options);
                    return;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            Log.warn("Gave up waiting for the Minecraft client; runtime injection did not complete");
        }, "wraith-injection-watcher");
        watcher.setDaemon(true);
        watcher.start();
    }
}
