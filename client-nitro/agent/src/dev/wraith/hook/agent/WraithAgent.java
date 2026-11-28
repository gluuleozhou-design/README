package dev.wraith.hook.agent;

import java.lang.instrument.Instrumentation;

/**
 * The Wraith Reflect Edition instrumentation agent.
 * <p>
 * Launched with {@code -javaagent:wraith-agent.jar}, it registers one {@link RenderTransformer} that
 * adds a call to {@code dev.wraith.hook.WraithHooks} at the head or tail of a small, fixed set of
 * Minecraft render and input methods — the features (Freelook, X-ray, the glow-outline ESP style)
 * that have no Fabric event and no reflectable field, and so can't be done from the mod alone. Every
 * injection is a plain method call; all logic lives in {@code WraithHooks} in the mod. The agent
 * adds <b>no</b> hook that changes what is sent to a server.
 * <p>
 * The injected call resolves {@code WraithHooks} in the transformed class's own class loader (Fabric's
 * Knot), i.e. the mod's copy, so the agent and the mod need not share state. If the agent is absent,
 * those features are simply off and the rest of Wraith runs as an ordinary Fabric mod.
 */
public final class WraithAgent {
    private WraithAgent() {}

    /** Attached at launch via {@code -javaagent}. */
    public static void premain(String args, Instrumentation inst) {
        start(inst);
    }

    /** If ever attached to a running VM (needs {@code -Djdk.attach.allowAttachSelf=true}); not used by default. */
    public static void agentmain(String args, Instrumentation inst) {
        start(inst);
    }

    private static void start(Instrumentation inst) {
        try {
            inst.addTransformer(new RenderTransformer(), true);
            System.out.println("[Wraith] render-pipeline agent attached");
        } catch (Throwable t) {
            System.err.println("[Wraith] agent failed to attach: " + t);
        }
    }
}
