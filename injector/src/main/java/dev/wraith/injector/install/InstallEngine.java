package dev.wraith.injector.install;

import dev.wraith.injector.core.Diagnostics;
import dev.wraith.injector.model.Instance;
import dev.wraith.injector.model.InstallResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Pre-launch install: the "launcher" half of the tool (the screenshot's one-click install).
 *
 * <p>Two modes:</p>
 * <ul>
 *   <li><b>mods</b> — copy the client jar into the instance's {@code mods} folder. On a Fabric
 *       instance this is the fully-supported path: next launch, Fabric discovers the mod and applies
 *       every mixin with full power. Simple, reversible, robust.</li>
 *   <li><b>javaagent</b> — add {@code -javaagent:wraith-agent.jar=client=...} to the instance's JVM
 *       arguments (Prism/MultiMC {@code instance.cfg}). This runs the agent's {@code premain} before
 *       the game loads — true pre-launch injection without touching the mods folder.</li>
 * </ul>
 *
 * <p>Every install is marked so it can be cleanly removed, and {@link #removeWhenProcessExits} wires
 * up the screenshot's "remove after close" behaviour.</p>
 */
public final class InstallEngine {

    public static final String INSTALLED_NAME = "wraith-client.jar";
    public static final String AGENT_NAME = "wraith-agent.jar";
    private static final String MARKER = "# wraith-loader managed";

    private final Diagnostics diag;

    public InstallEngine(Diagnostics diag) {
        this.diag = diag;
    }

    /** Copies the client jar into the instance's mods folder. */
    public InstallResult installMods(Instance instance, Path clientJar) {
        if (clientJar == null || !Files.isRegularFile(clientJar)) {
            return new InstallResult(false, "mods", null, false, "Client jar not found");
        }
        try {
            Path mods = instance.modsDir();
            Files.createDirectories(mods);
            Path target = mods.resolve(INSTALLED_NAME);
            Files.copy(clientJar, target, StandardCopyOption.REPLACE_EXISTING);
            diag.info("Installed client into " + target);
            return new InstallResult(true, "mods", target, false,
                    "Installed into mods — Wraith loads on next launch");
        } catch (IOException e) {
            diag.error("Mods install failed", e);
            return new InstallResult(false, "mods", null, false, "Install failed: " + e.getMessage());
        }
    }

    /** Copies the agent jar next to the instance and adds a {@code -javaagent} JVM arg (Prism/MMC). */
    public InstallResult installJavaagent(Instance instance, Path agentJar, Path clientJar) {
        if (agentJar == null || !Files.isRegularFile(agentJar)) {
            return new InstallResult(false, "javaagent", null, false, "Agent jar not found");
        }
        try {
            Path instanceRoot = instanceRoot(instance);
            Path agentTarget = instanceRoot.resolve(AGENT_NAME);
            Files.copy(agentJar, agentTarget, StandardCopyOption.REPLACE_EXISTING);
            Path clientTarget = null;
            if (clientJar != null && Files.isRegularFile(clientJar)) {
                clientTarget = instanceRoot.resolve(INSTALLED_NAME);
                Files.copy(clientJar, clientTarget, StandardCopyOption.REPLACE_EXISTING);
            }
            String arg = "-javaagent:" + agentTarget
                    + (clientTarget != null ? "=client=" + clientTarget : "");
            boolean patched = addJvmArg(instanceRoot.resolve("instance.cfg"), arg);
            if (!patched) {
                return new InstallResult(true, "javaagent", agentTarget, false,
                        "Agent copied to " + agentTarget + ". Could not auto-edit instance.cfg; add this "
                                + "JVM arg manually: " + arg);
            }
            diag.info("Added javaagent to instance.cfg: " + arg);
            return new InstallResult(true, "javaagent", agentTarget, false,
                    "Pre-launch agent installed — runs before the game next launch");
        } catch (IOException e) {
            diag.error("Javaagent install failed", e);
            return new InstallResult(false, "javaagent", null, false, "Install failed: " + e.getMessage());
        }
    }

    /** Removes anything this tool installed into the instance (both modes). */
    public InstallResult remove(Instance instance) {
        List<String> removed = new ArrayList<>();
        try {
            Path mod = instance.modsDir().resolve(INSTALLED_NAME);
            if (Files.deleteIfExists(mod)) {
                removed.add("mods/" + INSTALLED_NAME);
            }
            Path root = instanceRoot(instance);
            if (Files.deleteIfExists(root.resolve(AGENT_NAME))) {
                removed.add(AGENT_NAME);
            }
            if (Files.deleteIfExists(root.resolve(INSTALLED_NAME))) {
                removed.add(INSTALLED_NAME);
            }
            boolean unpatched = removeJvmArg(root.resolve("instance.cfg"));
            if (unpatched) {
                removed.add("instance.cfg javaagent arg");
            }
            String msg = removed.isEmpty() ? "Nothing installed to remove" : "Removed " + String.join(", ", removed);
            diag.info(msg);
            return new InstallResult(true, "remove", null, false, msg);
        } catch (IOException e) {
            diag.error("Remove failed", e);
            return new InstallResult(false, "remove", null, false, "Remove failed: " + e.getMessage());
        }
    }

    /**
     * Runs {@code cleanup} once the process with {@code pid} exits — the screenshot's "Wraith goes
     * as soon as the game closes". Returns immediately; the wait happens on a daemon thread.
     *
     * @return {@code true} if a watcher was armed, {@code false} if the process was already gone
     */
    public boolean removeWhenProcessExits(long pid, Runnable cleanup) {
        Optional<ProcessHandle> handle = ProcessHandle.of(pid);
        if (handle.isEmpty() || !handle.get().isAlive()) {
            diag.warn("Process " + pid + " is not alive; running cleanup now");
            safeRun(cleanup);
            return false;
        }
        diag.info("Armed remove-after-close for pid " + pid);
        handle.get().onExit().thenRun(() -> {
            diag.info("Process " + pid + " exited; running remove-after-close cleanup");
            safeRun(cleanup);
        });
        return true;
    }

    private void safeRun(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            diag.error("Cleanup task failed", t);
        }
    }

    private Path instanceRoot(Instance instance) {
        Path game = instance.gameDir();
        if (game.getFileName() != null
                && (game.getFileName().toString().equals(".minecraft")
                    || game.getFileName().toString().equals("minecraft"))) {
            return game.getParent();
        }
        return game;
    }

    /** Adds a JVM arg to a Prism/MultiMC {@code instance.cfg}, enabling the override flag. */
    private boolean addJvmArg(Path cfg, String arg) {
        if (!Files.isRegularFile(cfg)) {
            return false;
        }
        try {
            List<String> lines = new ArrayList<>(Files.readAllLines(cfg, StandardCharsets.UTF_8));
            boolean haveJvm = false;
            boolean haveOverride = false;
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line.startsWith("JvmArgs=")) {
                    haveJvm = true;
                    if (!line.contains(arg)) {
                        lines.set(i, line + (line.endsWith("=") ? "" : " ") + arg + "  " + MARKER);
                    }
                } else if (line.startsWith("OverrideJavaArgs=")) {
                    haveOverride = true;
                    lines.set(i, "OverrideJavaArgs=true");
                }
            }
            if (!haveJvm) {
                lines.add("JvmArgs=" + arg + "  " + MARKER);
            }
            if (!haveOverride) {
                lines.add("OverrideJavaArgs=true");
            }
            Files.write(cfg, lines, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            diag.warn("Could not patch " + cfg + ": " + e);
            return false;
        }
    }

    private boolean removeJvmArg(Path cfg) {
        if (!Files.isRegularFile(cfg)) {
            return false;
        }
        try {
            List<String> lines = Files.readAllLines(cfg, StandardCharsets.UTF_8);
            List<String> out = new ArrayList<>();
            boolean changed = false;
            for (String line : lines) {
                if (line.startsWith("JvmArgs=") && line.contains(MARKER)) {
                    // strip the managed javaagent fragment
                    String cleaned = line.replaceAll("\\s*-javaagent:[^\\s]*wraith-agent\\.jar\\S*", "")
                            .replace(MARKER, "").stripTrailing();
                    if (cleaned.equals("JvmArgs=")) {
                        changed = true;
                        continue; // drop empty line entirely
                    }
                    out.add(cleaned);
                    changed = true;
                } else {
                    out.add(line);
                }
            }
            if (changed) {
                Files.write(cfg, out, StandardCharsets.UTF_8);
            }
            return changed;
        } catch (IOException e) {
            diag.warn("Could not unpatch " + cfg + ": " + e);
            return false;
        }
    }
}
