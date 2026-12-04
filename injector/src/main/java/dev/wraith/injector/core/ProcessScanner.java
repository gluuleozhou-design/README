package dev.wraith.injector.core;

import com.sun.tools.attach.VirtualMachine;
import com.sun.tools.attach.VirtualMachineDescriptor;
import dev.wraith.injector.model.JvmProcess;
import dev.wraith.injector.model.MinecraftInfo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Discovers attachable JVMs and works out which ones are Minecraft.
 *
 * <p>Discovery is attach-native: {@link VirtualMachine#list()} enumerates exactly the JVMs this
 * user can attach to, each already carrying the attach id the injector needs — far more precise
 * than scanning every OS process by name the way the inert baseplate did. Each candidate is then
 * enriched with the fullest command line we can read (from {@code /proc/<pid>/cmdline} on Linux,
 * otherwise the VM descriptor) and run through {@link #analyze} to classify it.</p>
 *
 * <p>The classification logic is a pure function of the command line, so it is unit-tested directly
 * without needing a running game.</p>
 */
public final class ProcessScanner {

    private final Diagnostics diag;

    public ProcessScanner(Diagnostics diag) {
        this.diag = diag;
    }

    /** All attachable JVMs, Minecraft ones first. */
    public List<JvmProcess> scan() {
        List<JvmProcess> out = new ArrayList<>();
        List<VirtualMachineDescriptor> vms;
        try {
            vms = VirtualMachine.list();
        } catch (Throwable t) {
            diag.error("Could not enumerate JVMs via the Attach API", t);
            return out;
        }
        String self = selfPid();
        for (VirtualMachineDescriptor vmd : vms) {
            try {
                String pid = vmd.id();
                if (pid.equals(self)) {
                    continue; // never list ourselves as a target
                }
                String display = vmd.displayName();
                String cmd = readCommandLine(pid, display);
                MinecraftInfo mc = analyze(cmd);
                out.add(new JvmProcess(pid, display, cmd, mc, true));
            } catch (Throwable t) {
                diag.warn("Skipping a JVM during scan: " + t);
            }
        }
        out.sort((a, b) -> {
            if (a.isMinecraft() != b.isMinecraft()) {
                return a.isMinecraft() ? -1 : 1;
            }
            return a.pid().compareTo(b.pid());
        });
        diag.info("Scan found " + out.size() + " JVM(s), "
                + out.stream().filter(JvmProcess::isMinecraft).count() + " Minecraft");
        return out;
    }

    /** Only the Minecraft processes. */
    public List<JvmProcess> scanMinecraft() {
        return scan().stream().filter(JvmProcess::isMinecraft).toList();
    }

    private String readCommandLine(String pid, String fallback) {
        // Linux: /proc/<pid>/cmdline is NUL-separated and complete; no attach needed.
        try {
            Path cmdline = Path.of("/proc", pid, "cmdline");
            if (Files.isReadable(cmdline)) {
                byte[] raw = Files.readAllBytes(cmdline);
                String joined = new String(raw, StandardCharsets.UTF_8).replace('\0', ' ').trim();
                if (!joined.isBlank()) {
                    return joined;
                }
            }
        } catch (Throwable ignored) {
            // not Linux, or no permission — fall through to attach
        }
        // Everywhere else (Windows in particular): the VM descriptor's display name is often empty or
        // just a bare main class, so attach and read the target's real command line, JVM args and
        // classpath. That is what carries the Minecraft/Fabric/launcher markers analyze() looks for.
        String viaAttach = readViaAttach(pid);
        if (viaAttach != null && !viaAttach.isBlank()) {
            return viaAttach;
        }
        return fallback == null ? "" : fallback;
    }

    /** Attach to a JVM and read the properties that reveal whether it is Minecraft. Best-effort. */
    private String readViaAttach(String pid) {
        VirtualMachine vm = null;
        try {
            vm = VirtualMachine.attach(pid);
            java.util.Properties agent = vm.getAgentProperties();
            java.util.Properties sys = vm.getSystemProperties();
            StringBuilder sb = new StringBuilder();
            append(sb, agent.getProperty("sun.java.command"));   // main class + program args
            append(sb, agent.getProperty("sun.jvm.args"));        // -D..., -javaagent, etc.
            append(sb, sys.getProperty("java.class.path"));       // minecraft / fabric / forge jars
            append(sb, sys.getProperty("user.dir"));              // often the .minecraft / instance dir
            append(sb, sys.getProperty("sun.java.launcher"));
            return sb.toString().trim();
        } catch (Throwable t) {
            diag.warn("Could not read JVM " + pid + " via attach (" + t.getClass().getSimpleName() + ")");
            return null;
        } finally {
            if (vm != null) {
                try {
                    vm.detach();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static void append(StringBuilder sb, String s) {
        if (s != null && !s.isBlank()) {
            sb.append(s).append(' ');
        }
    }

    private static String selfPid() {
        try {
            return String.valueOf(ProcessHandle.current().pid());
        } catch (Throwable t) {
            return "-1";
        }
    }

    /**
     * Classifies a command line as Minecraft (or not). Pure and side-effect free so it can be
     * tested directly.
     *
     * @return a {@link MinecraftInfo} if this looks like a Minecraft game, else {@code null}
     */
    public static MinecraftInfo analyze(String commandLine) {
        if (commandLine == null || commandLine.isBlank()) {
            return null;
        }
        String cl = commandLine;
        String low = cl.toLowerCase(Locale.ROOT);

        boolean looksMinecraft =
                low.contains("net.minecraft.client.main.main")
                        || low.contains("net.fabricmc.loader.impl.launch.knot.knotclient")
                        || low.contains("org.quiltmc.loader.impl.launch.knot.knotclient")
                        || low.contains("cpw.mods.bootstraplauncher")
                        || low.contains("com.moonsworth.lunar")
                        || low.contains("minecraft.launcher.brand")
                        || (low.contains("minecraft") && low.contains("--gamedir"))
                        || (low.contains("--version") && low.contains("minecraft"))
                        || low.contains(".minecraft")
                        // classpath / launcher markers (we now read the target's real classpath)
                        || low.contains("fabric-loader")
                        || low.contains("fabricmc")
                        || low.contains("quiltmc")
                        || low.contains("minecraftforge")
                        || low.contains("net.neoforged")
                        || low.contains("versions/") || low.contains("versions\\")
                        || (low.contains("minecraft") && low.contains(".jar"))
                        || (low.contains("minecraft") && low.contains("libraries"));

        if (!looksMinecraft) {
            return null;
        }

        String loader = "vanilla";
        if (low.contains("knot") && low.contains("quilt") || low.contains("org.quiltmc")) {
            loader = "quilt";
        } else if (low.contains("knotclient") || low.contains("fabricloader") || low.contains("fabric-loader")
                || low.contains("net.fabricmc")) {
            loader = "fabric";
        } else if (low.contains("cpw.mods.bootstraplauncher") || low.contains("minecraftforge") || low.contains("neoforge")) {
            loader = low.contains("neoforge") ? "neoforge" : "forge";
        } else if (low.contains("com.moonsworth.lunar")) {
            loader = "lunar";
        }

        String launcher = "vanilla";
        if (low.contains("prismlauncher") || low.contains("prism")) {
            launcher = "prism";
        } else if (low.contains("multimc")) {
            launcher = "multimc";
        } else if (low.contains("polymc")) {
            launcher = "polymc";
        } else if (low.contains("lunarclient") || low.contains("com.moonsworth")) {
            launcher = "lunar";
        } else if (low.contains("modrinth")) {
            launcher = "modrinth";
        }

        String version = extractVersion(cl);
        Path gameDir = extractPathArg(cl, "--gameDir");
        Path instanceDir = inferInstanceDir(gameDir, cl);

        return new MinecraftInfo(version, loader, launcher, gameDir, instanceDir);
    }

    private static String extractVersion(String cl) {
        // explicit --version <x>
        String v = extractStringArg(cl, "--version");
        if (v != null && v.matches("\\d+\\.\\d+(\\.\\d+)?.*")) {
            return v;
        }
        // -Dminecraft.version=
        String sys = extractSystemProp(cl, "minecraft.version");
        if (sys != null) {
            return sys;
        }
        // a versions/<x>/ path segment
        int idx = cl.indexOf("versions/");
        if (idx < 0) {
            idx = cl.indexOf("versions\\");
        }
        if (idx >= 0) {
            String rest = cl.substring(idx + "versions/".length());
            int end = rest.indexOf('/');
            if (end < 0) {
                end = rest.indexOf('\\');
            }
            if (end < 0) {
                end = rest.indexOf(' ');
            }
            if (end > 0) {
                String seg = rest.substring(0, end);
                if (seg.matches(".*\\d+\\.\\d+.*")) {
                    return seg;
                }
            }
        }
        return "unknown";
    }

    private static String extractStringArg(String cl, String flag) {
        int idx = cl.indexOf(flag);
        if (idx < 0) {
            return null;
        }
        String rest = cl.substring(idx + flag.length()).stripLeading();
        if (rest.startsWith("=")) {
            rest = rest.substring(1);
        }
        rest = rest.stripLeading();
        int end = rest.indexOf(' ');
        return end < 0 ? rest : rest.substring(0, end);
    }

    private static String extractSystemProp(String cl, String key) {
        String token = "-D" + key + "=";
        int idx = cl.indexOf(token);
        if (idx < 0) {
            return null;
        }
        String rest = cl.substring(idx + token.length());
        int end = rest.indexOf(' ');
        return end < 0 ? rest : rest.substring(0, end);
    }

    private static Path extractPathArg(String cl, String flag) {
        String v = extractStringArg(cl, flag);
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Path.of(v);
        } catch (Exception e) {
            return null;
        }
    }

    private static Path inferInstanceDir(Path gameDir, String cl) {
        if (gameDir == null) {
            return null;
        }
        // Prism/MultiMC lay out <instance>/.minecraft; the instance dir is the parent of .minecraft.
        Path parent = gameDir.getFileName() != null
                && gameDir.getFileName().toString().equals(".minecraft")
                ? gameDir.getParent() : gameDir;
        return parent;
    }
}
