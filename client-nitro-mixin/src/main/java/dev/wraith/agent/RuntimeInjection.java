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
 * <p><b>Mixin edition.</b> This build wires into Minecraft with Mixin, so on injection it makes a
 * best-effort attempt to register {@code wraith.mixins.json} with a live Mixin environment. That
 * only helps for classes the game has <em>not loaded yet</em> — mixins cannot graft onto classes
 * already loaded — which is why this edition is meant for the launcher's <b>Install</b> (pre-launch)
 * flow, where Fabric applies every mixin on launch. A live <b>Attach</b> into an already-running
 * game brings Wraith's systems up but only gets the hooks whose target classes were still unloaded;
 * for full live attach use the Reflect edition instead.</p>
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
            tryLateMixinRegistration();
            boolean up = WraithClient.bootstrapFromAgent();
            Log.info("Runtime injection {}: Wraith is {}",
                    up ? "complete" : "incomplete", up ? "live" : "inactive");
        } catch (Throwable t) {
            Log.error("Runtime activation failed", t);
            SCHEDULED.set(false);
        }
    }

    /**
     * Best-effort: register Wraith's mixin config with a live Mixin environment. This only helps for
     * classes that have not been loaded yet (e.g. a very early pre-launch injection); mixins cannot
     * retroactively graft onto classes the game has already loaded. Done reflectively so the client
     * never hard-depends on Mixin internals, and failures are logged, not fatal.
     */
    private static void tryLateMixinRegistration() {
        try {
            Class<?> mixins = Class.forName("org.spongepowered.asm.mixin.Mixins");
            mixins.getMethod("addConfiguration", String.class).invoke(null, "wraith.mixins.json");
            Log.info("Registered wraith.mixins.json with the live Mixin environment (best effort)");
        } catch (ClassNotFoundException e) {
            Log.warn("Mixin subsystem not present; relying on hooks already applied at launch");
        } catch (Throwable t) {
            Log.warn("Late mixin registration unavailable (" + t.getClass().getSimpleName()
                    + "); already-loaded classes keep their launch-time hooks");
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
