package dev.wraith.injector.core;

import dev.wraith.injector.install.InstallEngine;
import dev.wraith.injector.model.InjectResult;
import dev.wraith.injector.model.InstallResult;
import dev.wraith.injector.model.Instance;
import dev.wraith.injector.model.JarInfo;
import dev.wraith.injector.model.JvmProcess;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The injector's façade: one object the CLI and GUI both drive.
 *
 * <p>It owns the pieces (scanner, inspector, attacher, installer) and exposes the high-level
 * operations a user actually performs — scan, inspect, attach-inject, install, remove — with the
 * bundled agent jar resolved automatically. Keeping this orchestration in one place means the CLI
 * and the GUI can never drift apart in behaviour.</p>
 */
public final class Injector {

    private final Diagnostics diag;
    private final ProcessScanner processScanner;
    private final InstanceScanner instanceScanner;
    private final Attacher attacher;
    private final InstallEngine installEngine;
    private Path agentJar;

    public Injector(Diagnostics diag) {
        this.diag = diag;
        this.processScanner = new ProcessScanner(diag);
        this.instanceScanner = new InstanceScanner(diag);
        this.attacher = new Attacher(diag);
        this.installEngine = new InstallEngine(diag);
        this.agentJar = AgentLocator.locate();
        if (agentJar == null) {
            diag.warn("wraith-agent.jar not found yet — set -Dwraith.agent.jar=... or build :agent");
        } else {
            diag.info("Using agent: " + agentJar);
        }
    }

    public Diagnostics diagnostics() {
        return diag;
    }

    public Path agentJar() {
        return agentJar;
    }

    public void setAgentJar(Path agentJar) {
        this.agentJar = agentJar;
        diag.info("Agent jar set to " + agentJar);
    }

    // ---- discovery ----

    public List<JvmProcess> scanProcesses() {
        return processScanner.scan();
    }

    public List<JvmProcess> scanMinecraft() {
        return processScanner.scanMinecraft();
    }

    public List<Instance> scanInstances() {
        return instanceScanner.scan();
    }

    public JarInfo inspect(Path clientJar) {
        JarInfo info = JarInspector.inspect(clientJar);
        if (info.valid()) {
            diag.info("Inspected " + clientJar.getFileName() + ": "
                    + (info.mod() != null ? info.mod().name() + " " + info.mod().version() : "(no fabric.mod.json)")
                    + ", runtime-injectable=" + info.runtimeInjectable()
                    + ", sha256=" + info.shortHash());
        } else {
            diag.warn("Rejected " + clientJar + ": " + info.error());
        }
        return info;
    }

    public Compatibility.Verdict compatibility(JarInfo jar, Instance instance) {
        return Compatibility.check(jar, instance);
    }

    // ---- live attach injection ----

    /** Attaches to a running Minecraft and injects the client jar. */
    public InjectResult injectInto(JvmProcess target, Path clientJar, Map<String, String> extraOpts) {
        if (agentJar == null) {
            return InjectResult.failed("No agent jar available; cannot inject", List.of());
        }
        diag.info("Live injection into " + target.label());
        return attacher.inject(target.pid(), agentJar, clientJar, extraOpts);
    }

    public Map<String, String> probe(JvmProcess target) {
        return attacher.readSystemProperties(target.pid());
    }

    // ---- pre-launch install ----

    public InstallResult installMods(Instance instance, Path clientJar) {
        return installEngine.installMods(instance, clientJar);
    }

    public InstallResult installJavaagent(Instance instance, Path clientJar) {
        return installEngine.installJavaagent(instance, agentJar, clientJar);
    }

    public InstallResult remove(Instance instance) {
        return installEngine.remove(instance);
    }

    public boolean removeWhenProcessExits(long pid, Runnable cleanup) {
        return installEngine.removeWhenProcessExits(pid, cleanup);
    }

    public InstallEngine installEngine() {
        return installEngine;
    }
}
