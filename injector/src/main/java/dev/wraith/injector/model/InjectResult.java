package dev.wraith.injector.model;

import java.util.List;
import java.util.Map;

/**
 * The outcome of a live attach injection, reconstructed from the agent's handshake report.
 * Mirrors {@code dev.wraith.agent.InjectionReport} on the injector side of the process boundary.
 *
 * @param ok                whether the agent reported success
 * @param phase             {@code agentmain} for attach, {@code premain} for pre-launch
 * @param fabricPresent     whether Fabric Loader was detected in the target
 * @param fabricMixins      whether the Mixin subsystem was detected
 * @param targetClassLoader the loader that hosts the game
 * @param classpathStrategy how the client jar was grafted on ({@code fabric-knot}, {@code system-append}, ...)
 * @param loadedClassCount  classes already loaded in the target when we attached
 * @param clientStatus      the status string the client's InjectedEntry returned
 * @param message           the agent's summary message
 * @param capabilities      per-capability verdicts (mixin-hooks, live-systems, ...)
 * @param transcript        the agent's full log transcript
 */
public record InjectResult(
        boolean ok,
        String phase,
        boolean fabricPresent,
        boolean fabricMixins,
        String targetClassLoader,
        String classpathStrategy,
        int loadedClassCount,
        String clientStatus,
        String message,
        Map<String, String> capabilities,
        List<String> transcript) {

    /** A result for the case where the agent never produced a handshake (hard attach failure). */
    public static InjectResult failed(String message, List<String> transcript) {
        return new InjectResult(false, "unknown", false, false, "", "none", 0, "",
                message, Map.of(), transcript == null ? List.of() : transcript);
    }
}
