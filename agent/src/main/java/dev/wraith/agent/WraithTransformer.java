package dev.wraith.agent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The agent's generic instrumentation surface.
 *
 * <p>Wraith's gameplay hooks ship as SpongePowered mixins inside the client jar, and those are
 * applied by Fabric's own transformer when the game launches — this class does not duplicate that.
 * What it provides is the low-level, framework-free hook point that proves the {@link
 * java.lang.instrument.Instrumentation} pipeline is live in the target JVM and gives Wraith a place
 * to apply raw bytecode edits to classes that load <em>after</em> injection (where Fabric's
 * launch-time pass can no longer reach).</p>
 *
 * <p>By default it is a transparent pass-through that only accounts for the classes flowing through
 * it, so installing it is always safe. Returning {@code null} from {@link #transform} means "leave
 * the bytes untouched".</p>
 */
final class WraithTransformer implements ClassFileTransformer {

    private final AgentLog log;
    private final AtomicLong seen = new AtomicLong();
    private final AtomicLong sinceInstall = new AtomicLong();

    WraithTransformer(AgentLog log) {
        this.log = log;
    }

    @Override
    public byte[] transform(ClassLoader loader,
                            String className,
                            Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain,
                            byte[] classfileBuffer) {
        try {
            seen.incrementAndGet();
            if (classBeingRedefined == null) {
                // A class loading for the first time after we attached. Candidate for post-attach hooks.
                sinceInstall.incrementAndGet();
            }
        } catch (Throwable t) {
            // A transformer must never throw into the host classloading path.
            log.warn("transform() bookkeeping error for " + className + ": " + t);
        }
        return null; // no modification by default
    }

    /** Total classes that have passed through the transformer. */
    long seenCount() {
        return seen.get();
    }

    /** Classes loaded fresh since the transformer was installed (a lower bound on live reach). */
    long freshSinceInstall() {
        return sinceInstall.get();
    }
}
